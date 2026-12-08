package io.github.mag1c3r.ymuc.client.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ApiException(message: String, val code: Int = 0) : IOException(message)

/**
 * Stream location of a track; preview = Yandex gave only 30 seconds (no Plus or not signed in).
 * [codec] is "mp3", "flac" or "flac-mp4"; [aesKey] is set when the file comes encrypted (AES-CTR, zero nonce).
 */
data class StreamUrl(val url: String, val preview: Boolean, val codec: String = "mp3", val aesKey: ByteArray? = null) {
    val lossless get() = codec.startsWith("flac")
}

/**
 * Yandex Music's API (api.music.yandex.net), the one its own apps use. Requests carry the
 * user's own token when signed in; without it the catalogue is readable and audio is a preview.
 */
class Api(private val auth: Auth) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun request(path: String): Request.Builder = Request.Builder()
        .url(if (path.startsWith("https://")) path else BASE + path)
        .header("X-Yandex-Music-Client", CLIENT)
        .header("Accept-Language", "ru")
        .apply {
            val token = auth.token
            if (token != null) header("Authorization", "OAuth $token")
            // Without an account Yandex wants to know the device for its landing lists (new releases, playlists).
            else header("X-Yandex-Music-Device", "os=Android; os_version=${android.os.Build.VERSION.RELEASE}; manufacturer=${android.os.Build.MANUFACTURER}; " +
                "model=${android.os.Build.MODEL}; clid=0; device_id=$DEVICE; uuid=$DEVICE")
        }

    private suspend fun call(req: Request): JSONObject = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val json = try { JSONObject(text) } catch (e: Exception) { throw ApiException("Яндекс Музыка ответила не так (${r.code})", r.code) }
            json.optJSONObject("error")?.let { throw ApiException(it.optString("message").ifEmpty { it.optString("name") }, r.code) }
            if (json.has("error") && json.opt("error") is String) throw ApiException(json.optString("error_description", json.optString("error")), r.code)
            if (!r.isSuccessful) throw ApiException("Ошибка ${r.code}", r.code)
            json
        }
    }

    suspend fun get(path: String): JSONObject = call(request(path).build())

    suspend fun post(path: String, form: Map<String, String>): JSONObject =
        call(request(path).post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()).build())

    suspend fun postJson(path: String, body: JSONObject): JSONObject =
        call(request(path).post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build())

    // ---- Account ----------------------------------------------------------------------------
    suspend fun account(): Account {
        val r = get("account/status").getJSONObject("result")
        val a = r.getJSONObject("account")
        val uid = a.opt("uid")?.toString()?.takeIf { ID.matches(it) } ?: throw ApiException("Вход не выполнен")
        return Account(uid, a.optString("login"), a.optString("displayName").ifEmpty { a.optString("fullName") },
            r.optJSONObject("plus")?.optBoolean("hasPlus") == true)
    }

    // ---- Catalogue ----------------------------------------------------------------------------
    suspend fun search(text: String): SearchResult {
        val r = get("search?text=${enc(text)}&type=all&page=0&nocorrect=false").getJSONObject("result")
        fun list(key: String) = r.optJSONObject(key)?.optJSONArray("results").objects()
        return SearchResult(
            tracks = list("tracks").mapNotNull { parseTrack(it) },
            albums = list("albums").mapNotNull { parseAlbum(it) },
            artists = list("artists").mapNotNull { parseArtist(it) },
            playlists = list("playlists").mapNotNull { parsePlaylist(it) },
        )
    }

    suspend fun album(id: String): Album {
        val r = get("albums/$id/with-tracks").getJSONObject("result")
        val base = parseAlbum(r) ?: throw ApiException("Альбом не найден")
        val volumes = r.optJSONArray("volumes").arrays().map { vol -> vol.objects().mapNotNull { parseTrack(it) } }
        return base.copy(volumes = volumes)
    }

    suspend fun artist(id: String): ArtistPage {
        val r = get("artists/$id/brief-info").getJSONObject("result")
        val artist = parseArtist(r.getJSONObject("artist")) ?: throw ApiException("Артист не найден")
        return ArtistPage(artist, r.optJSONArray("popularTracks").objects().mapNotNull { parseTrack(it) },
            r.optJSONArray("albums").objects().mapNotNull { parseAlbum(it) })
    }

    suspend fun artistTracks(id: String, page: Int = 0, size: Int = 50): List<Track> =
        get("artists/$id/tracks?page=$page&page-size=$size").getJSONObject("result").optJSONArray("tracks").objects().mapNotNull { parseTrack(it) }

    /** Artists Yandex counts as alike, the closest first. */
    suspend fun similarArtists(id: String): List<Artist> =
        get("artists/$id/similar").optJSONObject("result")?.optJSONArray("similarArtists").objects().mapNotNull { parseArtist(it) }

    /** Several artists at once, in the order of [ids]. */
    suspend fun artists(ids: List<String>): List<Artist> {
        if (ids.isEmpty()) return emptyList()
        val byId = get("artists?artist-ids=${ids.joinToString(",")}").optJSONArray("result").objects().mapNotNull { parseArtist(it) }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** The artist's own releases, newest first. */
    suspend fun artistReleases(id: String, size: Int = 4): List<Album> =
        get("artists/$id/direct-albums?page=0&page-size=$size&sort-by=year").getJSONObject("result").optJSONArray("albums").objects().mapNotNull { parseAlbum(it) }

    suspend fun tracks(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        val out = ArrayList<Track>()
        for (chunk in ids.chunked(100)) {
            val r = post("tracks", mapOf("track-ids" to chunk.joinToString(","), "with-positions" to "true"))
            out += r.optJSONArray("result").objects().mapNotNull { parseTrack(it) }
        }
        val byId = out.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** Yandex's «Новые релизы»: albums and singles out this week. */
    suspend fun newReleases(limit: Int = 40): List<Album> {
        val ids = get("landing3/new-releases").getJSONObject("result").optJSONArray("newReleases")
        val list = if (ids == null) emptyList() else (0 until ids.length()).map { ids.opt(it).toString() }
        return albums(list.take(limit))
    }

    /** Albums by id, in the order asked. */
    suspend fun albums(ids: List<String>): List<Album> {
        if (ids.isEmpty()) return emptyList()
        val found = post("albums", mapOf("album-ids" to ids.joinToString(","))).optJSONArray("result").objects().mapNotNull(::parseAlbum)
        val byId = found.associateBy { it.id }
        return ids.distinct().mapNotNull { byId[it] }
    }

    /** Yandex's «Популярные плейлисты», made by its editors. */
    suspend fun popularPlaylists(limit: Int = 30): List<Playlist> {
        val refs = get("landing3/new-playlists").getJSONObject("result").optJSONArray("newPlaylists").objects()
            .map { "${it.opt("uid")}:${it.opt("kind")}" }.take(limit)
        if (refs.isEmpty()) return emptyList()
        return post("playlists/list", mapOf("playlistIds" to refs.joinToString(","))).optJSONArray("result").objects().mapNotNull(::parsePlaylist)
    }

    suspend fun chart(): List<Track> =
        get("landing3/chart").getJSONObject("result").optJSONObject("chart")?.optJSONArray("tracks").objects()
            .mapNotNull { (it.optJSONObject("track") ?: it).let(::parseTrack) }

    // ---- Library (signed in) ----------------------------------------------------------------
    /** Liked tracks, the latest like first (by the like's own time, not the order Yandex happens to send). */
    suspend fun likedIds(uid: String): List<String> =
        get("users/$uid/likes/tracks").getJSONObject("result").optJSONObject("library")?.optJSONArray("tracks").objects()
            .mapNotNull { o -> o.opt("id")?.toString()?.takeIf { s -> ID.matches(s) }?.let { it to likeTime(o.optString("timestamp")) } }
            .withIndex().sortedWith(compareByDescending<IndexedValue<Pair<String, Long>>> { it.value.second }.thenBy { it.index })
            .map { it.value.first }

    private fun likeTime(s: String): Long =
        runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(Long.MIN_VALUE)

    suspend fun setLiked(uid: String, trackId: String, liked: Boolean) {
        post("users/$uid/likes/tracks/" + (if (liked) "add-multiple" else "remove"), mapOf("track-ids" to trackId))
    }

    suspend fun playlists(uid: String): List<Playlist> =
        get("users/$uid/playlists/list").optJSONArray("result").objects().mapNotNull { parsePlaylist(it) }

    suspend fun playlist(uid: String, kind: String): Pair<Playlist, List<Track>> {
        val r = get("users/$uid/playlists/$kind").getJSONObject("result")
        val p = parsePlaylist(r) ?: throw ApiException("Плейлист не найден")
        val items = r.optJSONArray("tracks").objects()
        val full = items.mapNotNull { it.optJSONObject("track")?.let(::parseTrack) }
        // Large playlists come with IDs only: fetch the rest.
        val missing = items.filter { it.optJSONObject("track") == null }.mapNotNull { it.opt("id")?.toString()?.takeIf { s -> ID.matches(s) } }
        return p to (full + tracks(missing))
    }

    suspend fun setDisliked(uid: String, trackId: String, disliked: Boolean) {
        post("users/$uid/dislikes/tracks/" + (if (disliked) "add-multiple" else "remove"), mapOf("track-ids" to trackId))
    }

    // ---- Моя волна (rotor) --------------------------------------------------------------------
    /** The next tracks of [station]; [queue] is the track playing now, so Yandex continues from it. */
    suspend fun waveTracks(station: String, queue: String?): WaveBatch {
        val r = get("rotor/station/$station/tracks?settings2=true" + (queue?.let { "&queue=${enc(it)}" } ?: "")).getJSONObject("result")
        return WaveBatch(r.optString("batchId").ifEmpty { null },
            r.optJSONArray("sequence").objects().mapNotNull { it.optJSONObject("track")?.let(::parseTrack) })
    }

    /** What the listener did: radioStarted, trackStarted, trackFinished or skip. Yandex tunes the wave by it. */
    suspend fun waveFeedback(station: String, type: String, batchId: String?, trackId: String? = null, playedSeconds: Double? = null) {
        val body = JSONObject().put("type", type).put("timestamp", System.currentTimeMillis() / 1000.0).put("from", "ymuc")
        trackId?.let { body.put("trackId", it) }
        playedSeconds?.let { body.put("totalPlayedSeconds", it) }
        postJson("rotor/station/$station/feedback" + (batchId?.let { "?batch-id=${enc(it)}" } ?: ""), body)
    }

    suspend fun waveSettings(station: String): WaveSettings {
        val s = get("rotor/station/$station/info").optJSONArray("result").objects().firstOrNull()?.optJSONObject("settings2")
            ?: return WaveSettings()
        return WaveSettings(s.optString("moodEnergy", "all"), s.optString("diversity", "default"), s.optString("language", "any"))
    }

    suspend fun setWaveSettings(station: String, s: WaveSettings) {
        postJson("rotor/station/$station/settings3", JSONObject().put("moodEnergy", s.mood).put("diversity", s.diversity)
            .put("language", s.language).put("type", "rotor"))
    }

    // ---- Lyrics ---------------------------------------------------------------------------------
    /** Yandex's lyrics as LRC (with timings) or plain text; null when it has none. */
    suspend fun lyrics(trackId: String, synced: Boolean): String? = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis() / 1000
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(SIGN_KEY.toByteArray(), "HmacSHA256")) }
        val sign = android.util.Base64.encodeToString(mac.doFinal("$trackId$ts".toByteArray()), android.util.Base64.NO_WRAP)
        val r = try { get("tracks/$trackId/lyrics?format=${if (synced) "LRC" else "TEXT"}&timeStamp=$ts&sign=${enc(sign)}") }
            catch (e: ApiException) { if (e.code == 404 || e.code == 400) return@withContext null else throw e }
        val url = r.optJSONObject("result")?.optString("downloadUrl")?.takeIf { it.startsWith("https://") } ?: return@withContext null
        http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }?.takeIf { it.isNotBlank() }
    }

    // ---- Audio --------------------------------------------------------------------------------
    /** The best MP3 Yandex gives this account, through the signed storage link its apps use. */
    /** The stream for [trackId] at the best bitrate up to [maxKbps] (the lowest one if all are higher). */
    suspend fun streamUrl(trackId: String, maxKbps: Int = 320): StreamUrl = withContext(Dispatchers.IO) {
        val infos = get("tracks/$trackId/download-info").optJSONArray("result").objects()
            .filter { it.optString("codec") == "mp3" }
        val full = infos.filter { !it.optBoolean("preview") }.ifEmpty { infos }
        val best = full.filter { it.optInt("bitrateInKbps") <= maxKbps }.maxByOrNull { it.optInt("bitrateInKbps") }
            ?: full.minByOrNull { it.optInt("bitrateInKbps") }
            ?: throw ApiException("Яндекс не отдаёт этот трек")
        android.util.Log.i("YMUC", "stream $trackId: mp3 ${full.map { it.optInt("bitrateInKbps") }.sorted()} kbps offered, took ${best.optInt("bitrateInKbps")} (limit $maxKbps)${if (best.optBoolean("preview")) ", preview" else ""}")
        val xml = http.newCall(request(best.getString("downloadInfoUrl")).build()).execute().use { it.body?.string().orEmpty() }
        fun tag(name: String) = Regex("<$name>([^<]+)</$name>").find(xml)?.groupValues?.get(1) ?: throw ApiException("Нет ссылки на файл")
        val host = tag("host"); val path = tag("path"); val ts = tag("ts"); val s = tag("s")
        val sign = md5(SALT + path.removePrefix("/") + s)
        StreamUrl("https://$host/get-mp3/$sign/$ts$path", best.optBoolean("preview"))
    }

    /**
     * The lossless file (FLAC) through get-file-info, the request Yandex's own apps use for «без потерь»; null when
     * Yandex gives this track or account no FLAC (then the caller takes the best MP3).
     */
    suspend fun losslessUrl(trackId: String): StreamUrl? = withContext(Dispatchers.IO) {
        for (transport in listOf("raw", "encraw")) {
            val ts = System.currentTimeMillis() / 1000
            val codecs = "flac,flac-mp4"
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(SIGN_KEY.toByteArray(), "HmacSHA256")) }
            val sign = android.util.Base64.encodeToString(mac.doFinal("$ts${trackId}lossless${codecs.replace(",", "")}$transport".toByteArray()),
                android.util.Base64.NO_WRAP).trimEnd('=')
            val r = http.newCall(request("get-file-info?ts=$ts&trackId=$trackId&quality=lossless&codecs=${enc(codecs)}&transports=$transport&sign=${enc(sign)}").build())
                .execute().use { it.code to it.body?.string().orEmpty() }
            if (r.first != 200) { android.util.Log.i("YMUC", "stream $trackId: lossless ($transport) refused ${r.first}: ${r.second.take(200)}"); continue }
            val info = runCatching { JSONObject(r.second) }.getOrNull()?.optJSONObject("result")?.optJSONObject("downloadInfo") ?: continue
            val codec = info.optString("codec"); val quality = info.optString("quality")
            val url = info.optString("url").ifEmpty { info.optJSONArray("urls")?.optString(0).orEmpty() }
            val aes = info.optString("key").takeIf { it.length == 32 || it.length == 64 }
            android.util.Log.i("YMUC", "stream $trackId: lossless asked → $quality $codec, ${info.optString("transport")}${if (aes != null) ", encrypted" else ""}")
            if (!codec.startsWith("flac") || !url.startsWith("https://")) return@withContext null
            if (info.optString("transport") == "encraw" && aes == null) continue
            return@withContext StreamUrl(url, false, codec, aes?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray())
        }
        null
    }

    /** The stream at [q]: FLAC for «Без потерь» when Yandex has it, else the best MP3 up to the quality's bitrate. */
    suspend fun streamUrl(trackId: String, q: Quality): StreamUrl {
        // The player opens a track many times (playback, the automix's reads); one link serves them all for a while.
        val memo = "$trackId:${q.name}"
        streams[memo]?.let { (s, at) -> if (System.currentTimeMillis() - at < 10 * 60_000L) return s }
        val s = (if (q.lossless) runCatching { losslessUrl(trackId) }.onFailure { android.util.Log.w("YMUC", "stream $trackId: lossless failed: ${it.message}") }
            .getOrNull() else null) ?: streamUrl(trackId, q.kbps)
        if (streams.size > 200) streams.clear()
        streams[memo] = s to System.currentTimeMillis()
        return s
    }
    private val streams = java.util.concurrent.ConcurrentHashMap<String, Pair<StreamUrl, Long>>()

    companion object {
        const val BASE = "https://api.music.yandex.net/"
        const val CLIENT = "YandexMusicAndroid/24023621"
        /** A random id for this run of the app, sent only while signed out. */
        private val DEVICE = java.util.UUID.randomUUID().toString().replace("-", "")
        private const val SALT = "XGRlBW9FXlekgbPrRHuSiA"
        /** Key the Yandex Music apps sign lyrics and get-file-info requests with. */
        private const val SIGN_KEY = "p93jhgh689SBReK6ghtw62"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
        fun JSONArray?.arrays(): List<JSONArray> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONArray(it) }
        private fun JSONObject.idString(key: String = "id"): String? = opt(key)?.toString()?.takeIf { ID.matches(it) }

        fun parseArtists(a: JSONArray?): List<ArtistRef> =
            a.objects().mapNotNull { o -> o.idString()?.let { ArtistRef(it, o.optString("name")) } }

        fun parseTrack(o: JSONObject): Track? {
            val id = o.idString() ?: o.optString("id").substringBefore(':').takeIf { ID.matches(it) } ?: return null
            val album = o.optJSONArray("albums").objects().firstOrNull()
            val cover = o.optString("coverUri").ifEmpty { album?.optString("coverUri").orEmpty() }.ifEmpty { null }
            val r128 = o.optJSONObject("r128")
            return Track(
                id = id,
                albumId = album?.idString(),
                title = o.optString("title"),
                version = o.optString("version").ifEmpty { null },
                artists = parseArtists(o.optJSONArray("artists")),
                coverUri = cover,
                durationMs = o.optLong("durationMs"),
                available = o.optBoolean("available", true),
                explicit = o.optString("contentWarning") == "explicit",
                lufs = r128?.optDouble("i")?.takeIf { !it.isNaN() },
                peakDb = r128?.optDouble("tp")?.takeIf { !it.isNaN() },
                fadeOutS = o.optJSONObject("fade")?.optDouble("outStart")?.takeIf { !it.isNaN() && it > 0 },
                genre = album?.optString("genre")?.ifEmpty { null },
            )
        }

        fun parseAlbum(o: JSONObject): Album? {
            val id = o.idString() ?: return null
            return Album(id, o.optString("title"), parseArtists(o.optJSONArray("artists")),
                o.optString("coverUri").ifEmpty { null }, o.optInt("year").takeIf { it > 0 }, o.optInt("trackCount"),
                released = o.optString("releaseDate").takeIf { it.isNotEmpty() }?.let { s ->
                    runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                })
        }

        fun parseArtist(o: JSONObject): Artist? {
            val id = o.idString() ?: return null
            return Artist(id, o.optString("name"), o.optJSONObject("cover")?.optString("uri")?.ifEmpty { null })
        }

        fun parsePlaylist(o: JSONObject): Playlist? {
            val uid = o.opt("uid")?.toString() ?: o.optJSONObject("owner")?.opt("uid")?.toString() ?: return null
            val kind = o.opt("kind")?.toString() ?: return null
            val cover = o.optJSONObject("cover")?.let { c -> c.optString("uri").ifEmpty { c.optJSONArray("itemsUri")?.optString(0) } }
                ?: o.optString("ogImage").ifEmpty { null }
            return Playlist(uid, kind, o.optString("title"), cover?.ifEmpty { null }, o.optInt("trackCount"),
                o.optJSONObject("owner")?.let { it.optString("name").ifEmpty { it.optString("login") } })
        }
    }
}
