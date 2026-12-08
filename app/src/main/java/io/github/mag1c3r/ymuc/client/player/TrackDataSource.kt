package io.github.mag1c3r.ymuc.client.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Quality
import io.github.mag1c3r.ymuc.client.data.Downloads
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.Cipher
import kotlin.math.min

/**
 * ymuc://track/<id> → where the audio actually is, in this order:
 *  1. «Скачанные» (encrypted file inside the app), when it holds the original;
 *  2. the mod's base for every track it has: that is the uncensored original, while Yandex
 *     may serve a censored version of the same track even with Plus (as the desktop mod does).
 *     It is streamed and cached like Yandex's audio (key b:<id>), never downloaded whole first;
 *  3. the playback cache, when the whole track is already there (works offline);
 *  4. Yandex's own stream for this account (cached while it plays).
 */
@OptIn(UnstableApi::class)
class TrackDataSource(private val app: App) : DataSource {
    private val listeners = ArrayList<TransferListener>()
    private var inner: DataSource? = null
    private var uri: Uri? = null

    class Factory(private val app: App) : DataSource.Factory {
        override fun createDataSource(): DataSource = TrackDataSource(app)
    }

    override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val id = dataSpec.uri.lastPathSegment?.takeIf { it.all(Char::isDigit) } ?: throw IOException("Неверный трек")
        runBlocking { app.restore.ready() }
        val inBase = app.restore.inBase(id)
        val download = app.downloads.file(id)
        if (download.isFile && app.downloads.isOriginal(id)) return delegate(EncryptedFileDataSource(app.downloads.key), dataSpec)

        var error: Exception? = null
        val cache = app.mediaCache
        fun cached(key: String): Boolean {
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            return length > 0 && cache.isCached(key, 0, length)
        }
        fun fromCache(key: String) = delegate(app.cacheFactory.createDataSource(), dataSpec.buildUpon().setUri("https://cache.invalid/$id").setKey(key).build())

        // Offline the base can only give what is already on the phone; a saved copy is better than waiting.
        if (inBase && (app.online() || app.restore.hasAudio(id) || !download.isFile)) {
            val restore = app.restore
            restore.legacyFile(id)?.let { f ->
                Log.i("YMUC", "track $id: base (file)"); restore.reportSuccess(id)
                return delegate(FileDataSource(), dataSpec.buildUpon().setUri(Uri.fromFile(f)).build())
            }
            val key = restore.cacheKey(id)
            if (cached(key)) { Log.i("YMUC", "track $id: base (cache)"); restore.reportSuccess(id); return fromCache(key) }
            // Streamed like any other track: a slow network buffers longer instead of failing.
            val urls = runCatching { runBlocking { restore.sources(id) } }.onFailure { error = it as? Exception }.getOrDefault(emptyList())
            for (url in urls) {
                try {
                    val n = delegate(app.cacheFactory.createDataSource(), dataSpec.buildUpon().setUri(url).setKey(key).build())
                    Log.i("YMUC", "track $id: base")
                    restore.reportSuccess(id)
                    return n
                } catch (e: IOException) {
                    error = e; runCatching { inner?.close() }; inner = null
                    Log.w("YMUC", "track $id: base source failed: ${e.message}")
                }
            }
            val title = app.track(id)?.let { "${it.artistLine} — ${it.fullTitle}" } ?: id
            restore.reportFailure(id, title,
                if (!app.online()) "нет интернета" else error?.message?.takeIf { it.isNotBlank() } ?: "источник базы недоступен")
        }
        if (download.isFile) return delegate(EncryptedFileDataSource(app.downloads.key), dataSpec)

        // Each quality is cached apart, so switching to «Превосходное» really brings the better file. FLAC is kept as
        // "y:<id>:flac" whatever its container (the extractor reads the file itself).
        val quality = app.quality.stream.value
        val cacheKey = "y:$id:${quality.kbps}"
        // For «Без потерь» an MP3 already cached does not stop the FLAC: Yandex is asked first (where it has no FLAC,
        // the MP3 it gives still comes from the cache).
        if (quality.lossless && cached("y:$id:flac")) return fromCache("y:$id:flac")
        if (!quality.lossless && cached(cacheKey)) return fromCache(cacheKey)

        val track = app.track(id)
        if (track?.available != false) {
            try {
                val s = runBlocking { app.api.streamUrl(id, quality) }
                // For a base track this is the fallback when the base failed: a full stream only, not a preview.
                if (!s.preview || !inBase) {
                    Log.i("YMUC", "track $id: yandex${if (s.preview) " preview" else ""}${if (s.lossless) " ${s.codec}" else ""}${if (inBase) " (base unavailable)" else ""}")
                    val key = if (s.preview) "p:$id" else if (s.lossless) "y:$id:flac" else cacheKey
                    // An encrypted file is decrypted on its way into the cache, so the cache holds the plain audio.
                    val source = s.aesKey?.let { k ->
                        CacheDataSource.Factory().setCache(app.mediaCache)
                            .setUpstreamDataSourceFactory { AesCtrDataSource(OkHttpDataSource.Factory(app.api.http).createDataSource(), k) }
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
                    } ?: app.cacheFactory.createDataSource()
                    return delegate(source, dataSpec.buildUpon().setUri(s.url).setKey(key).build())
                }
            } catch (e: Exception) { error = error ?: e }
        }
        // Offline: any quality already in the cache is better than nothing.
        (listOf("y:$id:flac") + Quality.entries.reversed().map { "y:$id:${it.kbps}" }).firstOrNull(::cached)?.let { return fromCache(it) }
        throw IOException(error?.message ?: "Трек недоступен", error)
    }

    private fun delegate(source: DataSource, spec: DataSpec): Long {
        listeners.forEach(source::addTransferListener)
        inner = source
        return source.open(spec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    override fun getUri(): Uri? = uri
    override fun getResponseHeaders(): Map<String, List<String>> = inner?.responseHeaders ?: emptyMap()
    override fun close() { try { inner?.close() } finally { inner = null } }
}

/** Yandex's encrypted lossless file (AES-CTR, zero nonce), decrypted on the fly from any position. */
@OptIn(UnstableApi::class)
class AesCtrDataSource(private val upstream: DataSource, private val key: ByteArray) : DataSource {
    private var cipher: Cipher? = null

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val n = upstream.open(dataSpec)
        val ctr = java.math.BigInteger.valueOf(dataSpec.position / 16).toByteArray().let { b ->
            ByteArray(16).also { out -> val src = b.takeLast(16).toByteArray(); System.arraycopy(src, 0, out, 16 - src.size, src.size) }
        }
        cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.IvParameterSpec(ctr))
            val skip = (dataSpec.position % 16).toInt()
            if (skip > 0) update(ByteArray(skip))
        }
        return n
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = upstream.read(buffer, offset, length)
        if (n > 0) cipher!!.update(buffer, offset, n, buffer, offset)
        return n
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() { try { upstream.close() } finally { cipher = null } }
}

/** Plays a «Скачанные» file: AES-CTR, decrypted on the fly from any position. */
@OptIn(UnstableApi::class)
class EncryptedFileDataSource(private val key: ByteArray) : BaseDataSource(false) {
    private var raf: RandomAccessFile? = null
    private var cipher: Cipher? = null
    private var remaining = 0L
    private var uri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val id = dataSpec.uri.lastPathSegment ?: throw IOException("Неверный трек")
        val file = App.instance.downloads.file(id)
        val (r, c) = Downloads.openDecrypting(file, key, dataSpec.position)
        raf = r; cipher = c
        val left = file.length() - Downloads.HEADER - dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(dataSpec.length, left) else left
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val n = raf!!.read(buffer, offset, min(length.toLong(), remaining).toInt())
        if (n <= 0) return C.RESULT_END_OF_INPUT
        val plain = cipher!!.update(buffer, offset, n)
        System.arraycopy(plain, 0, buffer, offset, plain.size)
        remaining -= plain.size
        bytesTransferred(plain.size)
        return plain.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try { raf?.close() } finally { raf = null; cipher = null; if (uri != null) transferEnded(); uri = null }
    }
}

