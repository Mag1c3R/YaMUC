package io.github.mag1c3r.ymuc.client.data

import io.github.mag1c3r.ymuc.client.App

import android.content.Context
import android.util.Base64
import io.github.mag1c3r.ymuc.client.mod.Restore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

sealed interface DownloadState {
    data class Running(val progress: Float) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * «Скачанные»: tracks stored inside the app only, like the original app's offline mode.
 * Files live in the app's private storage, encrypted with a key that never leaves the app,
 * so they play here and nowhere else. Nothing is written to shared storage.
 */
class Downloads(context: Context, private val api: Api, private val restore: Restore) {
    private val dir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val index = File(dir, "index.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    val key: ByteArray

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks
    private val _state = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val state: StateFlow<Map<String, DownloadState>> = _state

    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    /** Downloads whose audio came from the mod's base, i.e. the uncensored original. */
    private val fromBase = HashSet(prefs.getStringSet("fromBase", emptySet()) ?: emptySet())

    init {
        key = prefs.getString("key", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
            ?: ByteArray(32).also { SecureRandom().nextBytes(it); prefs.edit().putString("key", Base64.encodeToString(it, Base64.NO_WRAP)).apply() }
        _tracks.value = runCatching {
            val a = JSONArray(index.readText())
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Track::fromStored) }.filter { file(it.id).isFile }
        }.getOrDefault(emptyList())
    }

    fun file(id: String) = File(dir, "$id.ymd")

    /** False for a base track whose file came from Yandex: Yandex's copy may be the censored one. */
    fun isOriginal(id: String) = id in fromBase || !restore.inBase(id)

    private fun markSource(id: String, base: Boolean) = synchronized(fromBase) {
        if (if (base) fromBase.add(id) else fromBase.remove(id)) prefs.edit().putStringSet("fromBase", HashSet(fromBase)).apply()
    }

    /**
     * Re-downloads from the base every saved base track whose file came from Yandex
     * (versions before 0.1.1 took Yandex's audio, which is censored for some tracks).
     * The old file keeps playing until the original replaces it.
     */
    fun replaceCensored() {
        scope.launch {
            restore.ready()
            for (track in _tracks.value) {
                if (isOriginal(track.id) || jobs[track.id]?.isActive == true) continue
                _state.update { it + (track.id to DownloadState.Running(0f)) }
                val job = scope.launch {
                    val tmp = File(dir, "${track.id}.part")
                    try {
                        fetchFromBase(track, tmp)
                        tmp.renameTo(file(track.id))
                        markSource(track.id, true)
                        android.util.Log.i("YMUC", "download ${track.id}: replaced with the base original")
                    } catch (_: Exception) {
                        tmp.delete()
                    } finally {
                        _state.update { it - track.id }
                    }
                }
                jobs[track.id] = job
                job.join()
            }
        }
    }
    fun isDownloaded(id: String) = _tracks.value.any { it.id == id }

    private fun save() {
        val a = JSONArray(); _tracks.value.forEach { a.put(it.toJson()) }
        val tmp = File(dir, "index.json.tmp"); tmp.writeText(a.toString()); tmp.renameTo(index)
    }

    fun download(track: Track) {
        if (isDownloaded(track.id) || jobs[track.id]?.isActive == true) return
        _state.update { it + (track.id to DownloadState.Running(0f)) }
        jobs[track.id] = scope.launch {
            try {
                val tmp = File(dir, "${track.id}.part")
                val base = fetchInto(track, tmp)
                tmp.renameTo(file(track.id))
                markSource(track.id, base)
                synchronized(this@Downloads) { _tracks.update { listOf(track) + it.filter { t -> t.id != track.id } }; save() }
                _state.update { it - track.id }
            } catch (e: Exception) {
                File(dir, "${track.id}.part").delete()
                _state.update { it + (track.id to DownloadState.Failed(e.message ?: "Не удалось скачать")) }
            }
        }
    }

    fun downloadAll(list: List<Track>) = list.filter { it.playable }.forEach(::download)

    fun remove(id: String) {
        jobs.remove(id)?.cancel()
        file(id).delete()
        markSource(id, false)
        synchronized(this) { _tracks.update { it.filter { t -> t.id != id } }; save() }
        _state.update { it - id }
    }

    fun clearFailed(id: String) = _state.update { it - id }

    fun totalSize(): Long = dir.listFiles()?.filter { it.name.endsWith(".ymd") }?.sumOf { it.length() } ?: 0

    /**
     * Full audio only. A track from the mod's base is taken from the base: that is the original,
     * while Yandex may serve a censored version of it. Other tracks come from Yandex (full stream
     * for this account). Returns true when the audio came from the base.
     */
    private suspend fun fetchInto(track: Track, out: File): Boolean {
        restore.ready()
        var lastError: Exception? = null
        if (restore.inBase(track.id)) {
            try { fetchFromBase(track, out); restore.reportSuccess(track.id); return true } catch (e: Exception) {
                lastError = e
                restore.reportFailure(track.id, "${track.artistLine} — ${track.fullTitle}", "скачан у Яндекса: ${e.message ?: "база не ответила"}")
            }
        }
        if (track.available) {
            try {
                val s = api.streamUrl(track.id, App.instance.quality.download.value)
                if (!s.preview) {
                    val resp = withContext(Dispatchers.IO) { api.http.newCall(Request.Builder().url(s.url).build()).execute() }
                    resp.use {
                        if (!it.isSuccessful) throw ApiException("Файл недоступен (${it.code})")
                        val body = it.body ?: throw ApiException("Пустой ответ")
                        // Yandex's encrypted FLAC is stored decrypted (then encrypted with this app's key, like any download).
                        val input = s.aesKey?.let { k -> javax.crypto.CipherInputStream(body.byteStream(), Cipher.getInstance("AES/CTR/NoPadding")
                            .apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(ByteArray(16))) }) } ?: body.byteStream()
                        encrypt(input, body.contentLength(), out) { p -> progress(track.id, p) }
                    }
                    return false
                }
                lastError = lastError ?: ApiException("Яндекс даёт только превью: нужен вход и Плюс")
            } catch (e: Exception) { lastError = lastError ?: e }
        }
        throw lastError ?: ApiException("Трек недоступен")
    }

    private suspend fun fetchFromBase(track: Track, out: File) {
        progress(track.id, 0.1f)
        restore.readAudio(track.id) { input, length -> encrypt(input, length, out) { p -> progress(track.id, 0.1f + p * 0.9f) } }
    }

    private fun progress(id: String, p: Float) = _state.update { it + (id to DownloadState.Running(p.coerceIn(0f, 1f))) }

    private fun encrypt(input: InputStream, total: Long, out: File, onProgress: (Float) -> Unit) {
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }
        out.outputStream().buffered().use { o ->
            o.write(MAGIC); o.write(iv)
            val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
            while (input.read(buf).also { n = it } >= 0) {
                if (n == 0) continue
                o.write(cipher.update(buf, 0, n)); done += n
                if (total > 0) onProgress(done.toFloat() / total)
            }
            cipher.doFinal().takeIf { it.isNotEmpty() }?.let(o::write)
        }
    }

    companion object {
        val MAGIC = "YMD1".toByteArray()
        const val HEADER = 4 + 16

        /** A decrypting reader positioned at [position] of the plain audio (AES-CTR allows seeking). */
        fun openDecrypting(file: File, key: ByteArray, position: Long): Pair<RandomAccessFile, Cipher> {
            val raf = RandomAccessFile(file, "r")
            val head = ByteArray(HEADER); raf.readFully(head)
            if (!head.copyOfRange(0, 4).contentEquals(MAGIC)) { raf.close(); throw IllegalStateException("Повреждённый файл") }
            val iv = head.copyOfRange(4, HEADER)
            val block = position / 16
            val counter = BigInteger(1, iv).add(BigInteger.valueOf(block)).mod(BigInteger.ONE.shiftLeft(128)).toByteArray()
            val ctr = ByteArray(16); val src = if (counter.size > 16) counter.copyOfRange(counter.size - 16, counter.size) else counter
            System.arraycopy(src, 0, ctr, 16 - src.size, src.size)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ctr)) }
            val skip = (position % 16).toInt()
            if (skip > 0) cipher.update(ByteArray(skip))
            raf.seek(HEADER + position)
            return raf to cipher
        }
    }
}
