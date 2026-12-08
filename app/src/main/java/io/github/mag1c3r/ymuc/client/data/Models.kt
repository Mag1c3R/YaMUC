package io.github.mag1c3r.ymuc.client.data

import org.json.JSONArray
import org.json.JSONObject

data class ArtistRef(val id: String, val name: String)

data class Track(
    val id: String,
    val albumId: String?,
    val title: String,
    val version: String?,
    val artists: List<ArtistRef>,
    val coverUri: String?,
    val durationMs: Long,
    /** What Yandex says: false for tracks blocked in the region. */
    val available: Boolean,
    /** The mod can play it from its base. */
    val inBase: Boolean = false,
    val explicit: Boolean = false,
    /** Loudness from Yandex (r128): integrated, LUFS, and the true peak, dBTP. */
    val lufs: Double? = null,
    val peakDb: Double? = null,
    /** Where Yandex says the track starts to fade out, seconds. */
    val fadeOutS: Double? = null,
    /** The album's genre on Yandex («pop», «rusrap», «electronics»…): how the automix mixes the track. */
    val genre: String? = null,
) {
    val fullTitle: String get() = if (version.isNullOrBlank()) title else "$title ($version)"
    val artistLine: String get() = artists.joinToString(", ") { it.name }.ifEmpty { "Неизвестный исполнитель" }
    val playable: Boolean get() = available || inBase

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("albumId", albumId).put("title", title).put("version", version)
        .put("artists", JSONArray().apply { artists.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
        .put("coverUri", coverUri).put("durationMs", durationMs).put("available", available)
        .put("inBase", inBase).put("explicit", explicit)
        .apply { lufs?.let { put("lufs", it) }; peakDb?.let { put("peakDb", it) }; fadeOutS?.let { put("fadeOutS", it) }; genre?.let { put("genre", it) } }

    companion object {
        fun fromStored(o: JSONObject): Track? {
            val id = o.optString("id").takeIf { ID.matches(it) } ?: return null
            val artists = o.optJSONArray("artists")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { ArtistRef(it.optString("id"), it.optString("name")) }
            } ?: emptyList()
            return Track(id, o.optString("albumId").ifEmpty { null }.takeIf { it != "null" }, o.optString("title"),
                o.optString("version").ifEmpty { null }.takeIf { it != "null" }, artists,
                o.optString("coverUri").ifEmpty { null }.takeIf { it != "null" }, o.optLong("durationMs"),
                o.optBoolean("available", true), o.optBoolean("inBase"), o.optBoolean("explicit"),
                o.optDouble("lufs").takeIf { !it.isNaN() }, o.optDouble("peakDb").takeIf { !it.isNaN() },
                o.optDouble("fadeOutS").takeIf { !it.isNaN() }, o.optString("genre").ifEmpty { null })
        }
    }
}

data class Album(
    val id: String,
    val title: String,
    val artists: List<ArtistRef>,
    val coverUri: String?,
    val year: Int?,
    val trackCount: Int,
    val volumes: List<List<Track>> = emptyList(),
    /** The release day (epoch millis), when Yandex gives it. */
    val released: Long? = null,
) {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
    val tracks: List<Track> get() = volumes.flatten()
}

data class Artist(val id: String, val name: String, val coverUri: String?)

data class ArtistPage(val artist: Artist, val popular: List<Track>, val albums: List<Album>)

data class Playlist(
    val uid: String,
    val kind: String,
    val title: String,
    val coverUri: String?,
    val trackCount: Int,
    val owner: String?,
)

data class SearchResult(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
)

data class WaveBatch(val batchId: String?, val tracks: List<Track>)

/** «Моя волна» settings, as Yandex names them: moodEnergy, diversity, language. */
data class WaveSettings(val mood: String = "all", val diversity: String = "default", val language: String = "any")

data class Account(val uid: String, val login: String, val name: String, val hasPlus: Boolean)

val ID = Regex("^\\d{1,20}$")

/** avatars.yandex.net/…/%% → https URL of the given size. */
fun coverUrl(uri: String?, size: Int = 400): String? =
    uri?.takeIf { it.isNotBlank() }?.let { "https://" + it.removePrefix("https://").replace("%%", "${size}x$size") }

fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
