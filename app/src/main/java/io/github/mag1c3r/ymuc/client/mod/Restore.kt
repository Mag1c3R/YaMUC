package io.github.mag1c3r.ymuc.client.mod

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Album
import io.github.mag1c3r.ymuc.client.data.Api
import io.github.mag1c3r.ymuc.client.data.ArtistRef
import io.github.mag1c3r.ymuc.client.data.ID
import io.github.mag1c3r.ymuc.client.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A base track that played in Yandex's version because the base did not give its audio. */
data class BaseFailure(val trackId: String, val title: String, val reason: String, val time: Long = System.currentTimeMillis())

/** What the settings screen shows about the mod. */
data class ModState(
    val loaded: Boolean = false,
    val enabled: Boolean = false,
    val externalAllowed: Boolean = false,
    val count: Int = 0,
    val error: String = "",
)

/**
 * The mod inside the client — the same rules as restore.js on the web and desktop
 * (approach and data format: FckCensor by Hazzz895, MIT):
 *  - tracks of the base are playable and not grey, masked titles («так по***») get the original;
 *  - tracks cut out of albums and artist pages are put back in place;
 *  - search also finds tracks Yandex removed from its results;
 *  - audio of blocked tracks comes from the base through the shared service.
 */
@OptIn(UnstableApi::class)
class Restore(context: Context) {
    private val host = ServiceHost(context)
    private val prefs = context.getSharedPreferences("mod", Context.MODE_PRIVATE)
    /** The base's track IDs from the last successful load: known at once on the next launch. */
    private val idsFile = File(context.filesDir, "base-ids.txt")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audioDir = File(context.cacheDir, "base-audio").apply { mkdirs() }

    private val _state = MutableStateFlow(ModState())
    val state: StateFlow<ModState> = _state

    @Volatile private var ids: Set<String> = emptySet()
    @Volatile private var titles: Map<String, String> = emptyMap()
    @Volatile private var names: Map<String, String> = emptyMap()
    @Volatile private var covers: Map<String, String> = emptyMap()
    @Volatile private var durations: Map<String, Long> = emptyMap()
    @Volatile private var albumVolumes: Map<String, List<List<String>>> = emptyMap()
    @Volatile private var artistInsertions: Map<String, List<Pair<String, Int>>> = emptyMap()

    private val _failure = MutableStateFlow<BaseFailure?>(null)
    /** The last base track that could not play uncensored; cleared when one plays from the base. */
    val failure: StateFlow<BaseFailure?> = _failure

    init {
        // Without this, a track played before the catalogue loads (or when it fails to load)
        // is not known as a base track and silently plays Yandex's possibly censored version.
        ids = runCatching { idsFile.readLines().filter { ID.matches(it) }.toHashSet() }.getOrDefault(emptySet())
        host.onChanged = { refresh() }
        refresh()
        // The service keeps its saved base for 6 hours; a fresh app start checks GitHub anyway, in the
        // background after the saved copy is shown, but not again when reopened within 15 minutes.
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("baseCheckedAt", 0) > 15 * 60 * 1000L) {
            prefs.edit().putLong("baseCheckedAt", now).apply()
            refresh(force = true)
        }
    }

    val enabled: Boolean get() = if (_state.value.loaded && _state.value.error.isEmpty()) _state.value.enabled else prefs.getBoolean("enabled", true)

    fun reportFailure(id: String, title: String, reason: String) { _failure.value = BaseFailure(id, title, reason) }
    fun reportSuccess(id: String) { if (_failure.value != null) _failure.value = null }

    private var prefetchJob: Job? = null

    /** Loads the base's audio for [id] into the playback cache ahead of time (the next track in the queue). */
    fun prefetch(id: String) {
        if (!inBase(id) || hasAudio(id)) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            for (url in runCatching { sources(id) }.getOrDefault(emptyList())) {
                val writer = CacheWriter(App.instance.cacheFactory.createDataSourceForDownloading(),
                    DataSpec.Builder().setUri(url).setKey(cacheKey(id)).build(), null, null)
                val stop = currentCoroutineContext()[Job]?.invokeOnCompletion { writer.cancel() }
                try { writer.cache(); return@launch } catch (_: IOException) { } finally { stop?.dispose() }
                if (currentCoroutineContext()[Job]?.isActive == false) return@launch
            }
        }
    }

    fun inBase(id: String) = enabled && id in ids

    /** A few random base track IDs (for «Моя волна» without cens.), skipping [exclude]. */
    fun randomBaseIds(n: Int, exclude: Set<String>): List<String> =
        if (!enabled) emptyList() else ids.toList().shuffled().asSequence().filter { it !in exclude }.take(n).toList()

    /** Waits (briefly) for the catalogue, so a track played right after launch still gets the base's audio. */
    suspend fun ready(timeoutMs: Long = 8_000) {
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { state.first { it.loaded } }
    }

    /** The base's audio for [id] is already on the phone (plays offline). */
    fun hasAudio(id: String) = legacyFile(id) != null || cachedFully(id)

    /** Key of a base track's audio in the playback cache. */
    fun cacheKey(id: String) = "b:$id"

    /** Whole base audio downloaded by versions before 0.1.3 (cacheDir/base-audio). */
    fun legacyFile(id: String): File? = File(audioDir, "$id.mp3").takeIf { it.length() > 0 }

    fun cachedFully(id: String): Boolean = runCatching {
        val cache = App.instance.mediaCache
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey(id)))
        length > 0 && cache.isCached(cacheKey(id), 0, length)
    }.getOrDefault(false)

    fun refresh(force: Boolean = false) {
        scope.launch {
            val r = runCatching { host.message(JSONObject().put("type", if (force) "refresh" else "catalog")) }.getOrNull()
            if (r == null || !r.optBoolean("ok")) {
                _state.value = _state.value.copy(loaded = true, error = r?.optString("error").orEmpty().ifEmpty { "Служба мода не ответила" })
                return@launch
            }
            withContext(Dispatchers.Default) { parse(r) }
            val enabled = r.optBoolean("enabled")
            prefs.edit().putBoolean("enabled", enabled).apply()
            if (enabled && ids.isNotEmpty()) withContext(Dispatchers.IO) {
                runCatching { val tmp = File(idsFile.path + ".tmp"); tmp.writeText(ids.joinToString("\n")); tmp.renameTo(idsFile) }
            }
            _state.value = ModState(true, r.optBoolean("enabled"), r.optBoolean("externalAllowed"), r.optInt("count"), r.optString("error"))
        }
    }

    private fun parse(r: JSONObject) {
        val enabled = r.optBoolean("enabled")
        val fresh = r.optJSONArray("ids").strings().filter { ID.matches(it) }.toHashSet()
        ids = if (!enabled) emptySet() else fresh.ifEmpty { ids }
        val m = r.optJSONObject("meta") ?: JSONObject()
        titles = m.optJSONObject("tracks").entries().mapNotNull { (k, v) -> (v as? JSONObject)?.optString("title")?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
        // Yandex gives a hidden track no cover; the base has its album's.
        covers = m.optJSONObject("tracks").entries().mapNotNull { (k, v) -> (v as? JSONObject)?.optString("coverUri")?.takeIf { COVER.matches(it) }?.let { k to it } }.toMap()
        names = m.optJSONObject("names").entries().mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        durations = m.optJSONObject("durations").entries().mapNotNull { (k, v) -> (v as? Number)?.toLong()?.let { k to it } }.toMap()
        albumVolumes = m.optJSONObject("albums").entries().mapNotNull { (k, v) ->
            val vols = (v as? JSONObject)?.optJSONArray("volumes") ?: return@mapNotNull null
            k to (0 until vols.length()).map { i -> vols.optJSONArray(i).strings() }
        }.toMap()
        artistInsertions = m.optJSONObject("artistsInsertions").entries().mapNotNull { (k, v) ->
            val list = (v as? JSONObject)?.optJSONArray("tracks") ?: return@mapNotNull null
            k to (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { o -> o.optString("releaseId").takeIf { ID.matches(it) }?.let { it to o.optInt("index", -1) } } }
        }.toMap()
    }

    // ---- Settings ---------------------------------------------------------------------------
    suspend fun setEnabled(on: Boolean) {
        host.message(JSONObject().put("type", "toggle").put("enabled", on)); refresh()
    }

    suspend fun setExternalAllowed(on: Boolean) {
        host.request("set", JSONObject().put("allowExternalSources", on)); refresh()
    }

    // ---- Tracks -------------------------------------------------------------------------------
    /** «так по***» fits «так похуй»: every masked run stands for a few non-space characters. */
    private fun fitsMask(masked: String, original: String): Boolean {
        if ('*' !in masked || original.isEmpty() || '*' in original) return false
        val pattern = Regex("(\\*+)").split(masked).let { parts ->
            val stars = Regex("\\*+").findAll(masked).map { it.value.length }.toList()
            buildString {
                parts.forEachIndexed { i, p -> append(Regex.escape(p)); if (i < stars.size) append("\\S{1,${stars[i] + 3}}") }
            }
        }
        return runCatching { Regex("^$pattern$", RegexOption.IGNORE_CASE).matches(original) }.getOrDefault(false)
    }

    fun fix(t: Track): Track {
        if (!enabled) return t
        val own = titles[t.id]
        val title = own ?: names[t.id]?.takeIf { fitsMask(t.title, it) } ?: t.title
        val base = t.id in ids
        val duration = if (t.durationMs > 0) t.durationMs else durations[t.id] ?: 0
        val cover = t.coverUri ?: covers[t.id]
        return if (title == t.title && base == t.inBase && duration == t.durationMs && cover == t.coverUri) t
        else t.copy(title = title, inBase = base, durationMs = duration, coverUri = cover)
    }

    fun fixAll(list: List<Track>) = list.map(::fix)

    /** Puts tracks cut out of the album back where they were in the original order. */
    suspend fun fillAlbum(album: Album, api: Api): Album {
        val fixed = album.copy(volumes = album.volumes.map(::fixAll))
        val order = albumVolumes[album.id] ?: return fixed
        if (!enabled) return fixed
        val present = fixed.tracks.map { it.id }.toHashSet()
        val missing = order.flatMap { it }.filter { it in ids && it !in present }
        if (missing.isEmpty()) return fixed
        val loaded = runCatching { api.tracks(missing) }.getOrDefault(emptyList()).associateBy { it.id }
        val volumes = fixed.volumes.map { it.toMutableList() }.toMutableList()
        order.forEachIndexed { vi, vol ->
            while (volumes.size <= vi) volumes += mutableListOf<Track>()
            val list = volumes[vi]
            vol.forEachIndexed { ii, tid ->
                val t = loaded[tid] ?: return@forEachIndexed
                if (list.any { it.id == tid }) return@forEachIndexed
                var at = 0
                for (j in ii - 1 downTo 0) { val k = list.indexOfFirst { it.id == vol[j] }; if (k >= 0) { at = k + 1; break } }
                list.add(at, fix(t.copy(albumId = t.albumId ?: album.id, coverUri = t.coverUri ?: album.coverUri)))
            }
        }
        return fixed.copy(volumes = volumes, trackCount = volumes.sumOf { it.size })
    }

    /** Tracks cut out of an artist's track list, at their original positions. */
    suspend fun fillArtist(artistId: String, list: List<Track>, api: Api): List<Track> {
        val fixed = fixAll(list)
        val wanted = artistInsertions[artistId]?.filter { (id, _) -> id in ids && fixed.none { it.id == id } } ?: return fixed
        if (wanted.isEmpty() || !enabled) return fixed
        val loaded = runCatching { api.tracks(wanted.map { it.first }) }.getOrDefault(emptyList()).associateBy { it.id }
        val out = fixed.toMutableList()
        for ((id, index) in wanted) {
            val t = loaded[id] ?: continue
            out.add(if (index in 0..out.size) index else out.size, fix(t))
        }
        return out
    }

    /** The base's search (every word must match the title or the artist). */
    suspend fun search(query: String): List<BaseHit> {
        if (!enabled) return emptyList()
        val r = runCatching { host.message(JSONObject().put("type", "search").put("query", query.take(160))) }.getOrNull() ?: return emptyList()
        val list = r.optJSONArray("results") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("id").takeIf { ID.matches(it) } ?: return@mapNotNull null
            BaseHit(id, o.optString("title"), o.optString("artists"), o.optLong("durationMs"), o.optBoolean("synthetic"))
        }
    }

    /** Base hits as tracks: real Yandex data where Yandex has the track, the base's own otherwise. */
    suspend fun hitsAsTracks(hits: List<BaseHit>, api: Api): List<Track> {
        val real = runCatching { api.tracks(hits.filter { !it.synthetic }.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
        return hits.map { h ->
            real[h.id]?.let(::fix) ?: Track(h.id, null, h.title.ifEmpty { "Трек ${h.id}" }, null,
                h.artists.split(", ").filter { it.isNotBlank() }.map { ArtistRef("", it) }, null, h.durationMs, false, inBase = true)
        }
    }

    /** Site search + base: tracks Yandex left out of its results go first. */
    suspend fun extraSearchTracks(query: String, present: Set<String>, api: Api, limit: Int = 5): List<Track> {
        if (!enabled || query.filter { it.isLetterOrDigit() }.length < 2) return emptyList()
        val hits = search(query).filter { it.id in ids && it.id !in present && !it.synthetic }.take(limit)
        if (hits.isEmpty()) return emptyList()
        return runCatching { api.tracks(hits.map { it.id }) }.getOrDefault(emptyList()).map(::fix)
    }

    private val sourceCache = HashMap<String, List<String>>()

    /**
     * Where the base keeps the audio of [id]: checked URLs, own source first. The client streams
     * them itself like any track, so a slow mobile network only means a longer buffer, not a failure
     * (the service's audio() must fetch the whole file within a few seconds).
     */
    suspend fun sources(id: String): List<String> {
        synchronized(sourceCache) { sourceCache[id] }?.let { return it }
        val r = withTimeoutOrNull(20_000) { runCatching { host.message(JSONObject().put("type", "sources").put("id", id)) }.getOrNull() }
            ?: throw IOException("служба мода не ответила")
        if (!r.optBoolean("ok")) throw IOException(r.optString("error").ifEmpty { "трека нет в базе" })
        val urls = r.optJSONArray("urls").strings().filter(::trustedUrl)
        if (urls.isEmpty()) throw IOException("у трека нет источника")
        synchronized(sourceCache) { sourceCache[id] = urls }
        return urls
    }

    private fun trustedUrl(url: String) = runCatching {
        val u = java.net.URI(url)
        u.scheme == "https" && u.host == "raw.githubusercontent.com" && u.port == -1 && u.userInfo == null
    }.getOrDefault(false)

    /** Reads the whole base audio of [id] (for «Скачанные»), through the playback cache, with no deadline. */
    suspend fun <T> readAudio(id: String, block: (InputStream, Long) -> T): T = withContext(Dispatchers.IO) {
        legacyFile(id)?.let { f -> return@withContext f.inputStream().use { block(it, f.length()) } }
        var error: Exception? = null
        for (url in sources(id)) {
            val source = App.instance.cacheFactory.createDataSource()
            val spec = DataSpec.Builder().setUri(url).setKey(cacheKey(id)).build()
            try {
                val length = source.open(spec)
                return@withContext block(source.asStream(), length)
            } catch (e: IOException) { error = e } finally { runCatching { source.close() } }
        }
        throw error ?: IOException("база не отдала трек")
    }

    private fun trimAudioCache(limit: Long = 300L * 1024 * 1024) {
        val files = audioDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) { total += f.length(); if (total > limit) f.delete() }
    }

    fun audioCacheSize(): Long = audioDir.listFiles()?.sumOf { it.length() } ?: 0
    fun clearAudioCache() { audioDir.listFiles()?.forEach { it.delete() } }

    data class BaseHit(val id: String, val title: String, val artists: String, val durationMs: Long, val synthetic: Boolean)

    private companion object {
        fun DataSource.asStream(): InputStream = object : InputStream() {
            override fun read(b: ByteArray, off: Int, len: Int): Int = this@asStream.read(b, off, len).let { if (it == C.RESULT_END_OF_INPUT) -1 else it }
            override fun read(): Int { val one = ByteArray(1); var n: Int; do { n = read(one, 0, 1) } while (n == 0); return if (n < 0) -1 else one[0].toInt() and 0xFF }
        }
        // Yandex's image CDN only, as in the mod's core.js.
        val COVER = Regex("^avatars\\.yandex\\.net/get-music-content/[0-9]{1,12}/[A-Za-z0-9._-]{1,120}/%%$")
        fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
        fun JSONObject?.entries(): List<Pair<String, Any?>> = if (this == null) emptyList() else keys().asSequence().map { it to opt(it) }.toList()
    }
}
