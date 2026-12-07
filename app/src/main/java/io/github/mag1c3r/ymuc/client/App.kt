package io.github.mag1c3r.ymuc.client

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.mag1c3r.ymuc.client.data.Api
import io.github.mag1c3r.ymuc.client.data.Auth
import io.github.mag1c3r.ymuc.client.data.Downloads
import io.github.mag1c3r.ymuc.client.data.Track
import io.github.mag1c3r.ymuc.client.mod.Restore
import io.github.mag1c3r.ymuc.client.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
class App : Application() {
    lateinit var auth: Auth; private set
    lateinit var quality: io.github.mag1c3r.ymuc.client.data.QualitySettings; private set
    lateinit var api: Api; private set
    lateinit var restore: Restore; private set
    lateinit var downloads: Downloads; private set
    lateinit var network: io.github.mag1c3r.ymuc.client.data.Network; private set
    lateinit var player: PlayerController; private set
    lateinit var mediaCache: SimpleCache; private set
    lateinit var cacheFactory: CacheDataSource.Factory; private set
    lateinit var lyrics: io.github.mag1c3r.ymuc.client.data.LyricsRepo; private set
    lateinit var equalizer: io.github.mag1c3r.ymuc.client.data.EqualizerSettings; private set
    lateinit var transitions: io.github.mag1c3r.ymuc.client.player.Transitions; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val known = ConcurrentHashMap<String, Track>()
    private val _likes = MutableStateFlow<Set<String>>(emptySet())
    val likes: StateFlow<Set<String>> = _likes
    private val _searchHistory = MutableStateFlow<List<Track>>(emptyList())
    /** Tracks played from search results, newest first: the «История поиска» of the search tab. */
    val searchHistory: StateFlow<List<Track>> = _searchHistory

    override fun onCreate() {
        super.onCreate()
        instance = this
        auth = Auth(this)
        quality = io.github.mag1c3r.ymuc.client.data.QualitySettings(this)
        equalizer = io.github.mag1c3r.ymuc.client.data.EqualizerSettings(this)
        transitions = io.github.mag1c3r.ymuc.client.player.Transitions(this)
        api = Api(auth)
        lyrics = io.github.mag1c3r.ymuc.client.data.LyricsRepo(api, api.http)
        restore = Restore(this)
        _searchHistory.value = runCatching {
            val a = org.json.JSONArray(getSharedPreferences("settings", MODE_PRIVATE).getString("searchHistory", "[]"))
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Track::fromStored) }
        }.getOrDefault(emptyList())
        downloads = Downloads(this, api, restore)
        network = io.github.mag1c3r.ymuc.client.data.Network(this)
        downloads.replaceCensored()
        downloads.tracks.value.forEach(::remember)
        // Recently played audio stays on the device (up to 1 GB) and plays without network.
        mediaCache = SimpleCache(File(cacheDir, "media"), LeastRecentlyUsedCacheEvictor(1024L * 1024 * 1024), StandaloneDatabaseProvider(this))
        cacheFactory = CacheDataSource.Factory().setCache(mediaCache)
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(api.http))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        player = PlayerController(this, this)
        refreshAccount()
        // Keep the home screen widget in step with the player even when the service is not running yet.
        scope.launch {
            kotlinx.coroutines.flow.combine(player.state, likes) { s, l -> s to l }
                .collect { io.github.mag1c3r.ymuc.client.player.PlayerWidget.render(this@App) }
        }
        // The widget's progress bar moves on its own only while music plays (its clock ticks by itself).
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(5_000)
                if (player.state.value.playing && io.github.mag1c3r.ymuc.client.player.PlayerWidget.hasWidgets(this@App))
                    io.github.mag1c3r.ymuc.client.player.PlayerWidget.render(this@App)
            }
        }
    }

    fun remember(t: Track) { known[t.id] = t }
    fun track(id: String): Track? = known[id]

    fun refreshAccount() {
        if (auth.token == null) return
        scope.launch {
            runCatching { auth.saveAccount(api.account()) }
            loadLikes()
        }
    }

    suspend fun loadLikes() {
        val uid = auth.account.value?.uid ?: return
        runCatching { api.likedIds(uid) }.onSuccess { _likes.value = it.toSet() }
    }

    fun setLiked(track: Track, liked: Boolean) {
        val uid = auth.account.value?.uid ?: return
        _likes.update { if (liked) it + track.id else it - track.id }
        scope.launch {
            runCatching { api.setLiked(uid, track.id, liked) }.onFailure { _likes.update { s -> if (liked) s - track.id else s + track.id } }
        }
    }

    fun addToSearchHistory(t: Track) = saveSearchHistory(listOf(t) + _searchHistory.value.filter { it.id != t.id })
    fun removeFromSearchHistory(id: String) = saveSearchHistory(_searchHistory.value.filter { it.id != id })
    fun clearSearchHistory() = saveSearchHistory(emptyList())
    private fun saveSearchHistory(list: List<Track>) {
        _searchHistory.value = list.take(50)
        val a = org.json.JSONArray(); _searchHistory.value.forEach { a.put(it.toJson()) }
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("searchHistory", a.toString()).apply()
    }

    fun signOut() {
        auth.signOut()
        _likes.value = emptySet()
    }

    /** The phone has a working internet connection. */
    fun online(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun cacheSize(): Long = runCatching { mediaCache.cacheSpace }.getOrDefault(0) + restore.audioCacheSize()

    fun clearCache() {
        runCatching { mediaCache.keys.toList().forEach { mediaCache.removeResource(it) } }
        restore.clearAudioCache()
    }

    companion object {
        lateinit var instance: App; private set
    }
}
