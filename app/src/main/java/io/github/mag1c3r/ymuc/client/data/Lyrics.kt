package io.github.mag1c3r.ymuc.client.data

import android.util.Log
import android.util.LruCache
import io.github.mag1c3r.ymuc.client.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

/** [synced]: lines carry timings. [uncensored]: the text was taken instead of a censored one (or for a base track). */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String, val uncensored: Boolean = false)

/**
 * Lyrics of a track. Yandex's own first; for tracks of the mod's base, and whenever Yandex's text
 * has words masked with stars, the full text from LRCLIB (an open lyrics catalogue) is preferred.
 */
class LyricsRepo(private val api: Api, private val http: OkHttpClient) {
    private val cache = LruCache<String, Result<Lyrics?>>(64)

    suspend fun get(t: Track): Lyrics? {
        val key = t.id + ":" + t.inBase
        cache.get(key)?.let { return it.getOrThrow() }
        val r = runCatching { load(t) }
        if (r.isSuccess) cache.put(key, r)
        return r.getOrThrow()
    }

    private suspend fun load(t: Track): Lyrics? {
        // A base track's Yandex text is the censored release's: look for the full one first.
        if (t.inBase) lrclib(t)?.takeIf { !it.masked() }?.let { return it.copy(uncensored = true) }
        val yandex = runCatching { yandex(t.id) }.onFailure { Log.w("YMUC", "lyrics ${t.id}: ${it.message}") }.getOrNull()
        if (yandex != null && !yandex.masked()) return yandex
        val open = if (t.inBase) null else lrclib(t)
        if (open != null && !open.masked()) return open.copy(uncensored = yandex != null)
        return yandex ?: open
    }

    private suspend fun yandex(id: String): Lyrics? {
        api.lyrics(id, synced = true)?.let { parseLrc(it) }?.takeIf { it.isNotEmpty() }?.let { return Lyrics(it, true, "Яндекс Музыка") }
        return api.lyrics(id, synced = false)?.let { Lyrics(plain(it), false, "Яндекс Музыка") }
    }

    private suspend fun lrclib(t: Track): Lyrics? = withContext(Dispatchers.IO) {
        val artist = t.artists.firstOrNull()?.name.orEmpty()
        val title = t.title.replace(Regex("\\s*[(\\[](feat|ft|prod)\\.?[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "").trim()
        if (title.isEmpty()) return@withContext null
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title).apply { if (artist.isNotEmpty()) addQueryParameter("artist_name", artist) }.build()
        val body = runCatching {
            http.newCall(Request.Builder().url(url).header("User-Agent", "YaMUC/${BuildConfig.VERSION_NAME} (https://github.com/Mag1c3R/YaMUC)").build())
                .execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.onFailure { Log.w("YMUC", "lrclib: ${it.message}") }.getOrNull() ?: return@withContext null
        val list = runCatching { JSONArray(body) }.getOrNull() ?: return@withContext null
        val seconds = t.durationMs / 1000.0
        val candidates = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { !it.optBoolean("instrumental") }
            .filter { seconds <= 0 || abs(it.optDouble("duration", seconds) - seconds) <= 6 }
        val synced = candidates.mapNotNull { o -> o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }?.let(::parseLrc) }
            .filter { it.isNotEmpty() }.sortedBy { lines -> if (lines.any { masked(it.text) }) 1 else 0 }.firstOrNull()
        if (synced != null) return@withContext Lyrics(synced, true, "LRCLIB")
        candidates.mapNotNull { o -> o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" } }
            .sortedBy { if (masked(it)) 1 else 0 }.firstOrNull()?.let { Lyrics(plain(it), false, "LRCLIB") }
    }

    companion object {
        private val STAMP = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")

        fun parseLrc(text: String): List<LyricLine> {
            val out = ArrayList<LyricLine>()
            for (raw in text.lineSequence()) {
                val stamps = STAMP.findAll(raw).toList()
                if (stamps.isEmpty() || stamps.first().range.first != 0) continue
                val words = raw.substring(stamps.last().range.last + 1).trim()
                for (m in stamps) {
                    val (mm, ss, frac) = m.destructured
                    val ms = when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }
                    out += LyricLine(mm.toLong() * 60_000 + ss.toLong() * 1000 + ms, words)
                }
            }
            out.sortBy { it.timeMs }
            // Drop empty lines at the very start, keep pauses (♪) in the middle.
            return out.dropWhile { it.text.isEmpty() }
        }

        fun plain(text: String) = text.lines().map { LyricLine(-1, it.trim()) }.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }

        private val MASK = Regex("\\p{L}\\*+|\\*+\\p{L}|\\*{2,}")
        fun masked(s: String) = MASK.containsMatchIn(s)
        private fun Lyrics.masked() = lines.any { masked(it.text) }
    }
}
