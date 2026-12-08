package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Album
import io.github.mag1c3r.ymuc.client.data.Artist
import io.github.mag1c3r.ymuc.client.data.Playlist
import io.github.mag1c3r.ymuc.client.data.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What the home shelves and their full lists share, kept for the session so going back and forth is instant. */
object HomeData {
    private val app get() = App.instance
    private var liked: Pair<String, List<Track>>? = null
    private var releases: Pair<String, List<Album>>? = null

    /** Liked tracks, the latest like first. */
    suspend fun likes(uid: String): List<Track> {
        val key = "$uid:${app.likes.value.size}"
        liked?.let { if (it.first == key) return it.second }
        val tracks = app.restore.fixAll(app.api.tracks(app.api.likedIds(uid)))
        liked = key to tracks
        return tracks
    }

    private var fresh: List<Album>? = null
    private var popular: List<Playlist>? = null
    private var charted: List<Track>? = null
    private var listening: List<Album>? = null

    /** «Новые релизы»: what Yandex shows as out this week. */
    suspend fun newReleases(): List<Album> = fresh ?: app.api.newReleases().also { fresh = it }

    /** «Популярные плейлисты» by Yandex's editors. */
    suspend fun playlists(): List<Playlist> = popular ?: app.api.popularPlaylists().also { popular = it }

    /** «Чарт». */
    suspend fun chart(): List<Track> = charted ?: app.restore.fixAll(app.api.chart()).also { charted = it }

    /** «Все слушают»: the albums the chart's tracks come from, the hottest first. */
    suspend fun listening(): List<Album> =
        listening ?: app.api.albums(chart().mapNotNull { it.albumId }.distinct().take(30)).also { listening = it }

    private var style: Pair<String, List<Artist>>? = null
    private val inStyle = HashMap<String, List<Track>>()

    /** The artists met most often among the latest likes, for «В стиле»: one chip each. */
    suspend fun styleArtists(uid: String): List<Artist> {
        val latest = likes(uid).take(400)
        val key = latest.joinToString(",") { it.id }.hashCode().toString()
        style?.let { if (it.first == key) return it.second }
        val top = latest.flatMap { t -> t.artists.map { it.id } }.filter { it.isNotEmpty() && it.all(Char::isDigit) }
            .groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(10).map { it.key }
        val artists = app.api.artists(top)
        style = key to artists
        return artists
    }

    /** «В стиле <artist>»: the popular tracks of the artists alike, one round over them and then a second, so the
     *  shelf goes from artist to artist; what the listener already likes is left out. */
    suspend fun tracksInStyle(artistId: String): List<Track> {
        inStyle[artistId]?.let { return it }
        val alike = app.api.similarArtists(artistId).take(12).map { it.id }
        val liked = app.likes.value
        val byArtist = coroutineScope {
            alike.map { id ->
                async {
                    // Their own tracks first (not the ones they only sing on), as Yandex ranks them.
                    val list = runCatching { app.api.artistTracks(id, size = 10) }.getOrDefault(emptyList())
                    id to list.filter { it.artists.firstOrNull()?.id == id && it.playable && it.id !in liked }.take(2)
                }
            }.awaitAll()
        }.toMap()
        val seen = HashSet<String>()
        val out = (0 until 2).flatMap { round -> alike.mapNotNull { byArtist[it]?.getOrNull(round) } }.filter { seen.add(it.id) }
        return app.restore.fixAll(out).also { inStyle[artistId] = it }
    }

    /** What came out in the last half year from the artists the listener likes most, newest first. */
    suspend fun releases(uid: String): List<Album> {
        val latest = likes(uid).take(400)
        val key = latest.joinToString(",") { it.id }.hashCode().toString()
        releases?.let { if (it.first == key) return it.second }
        // The artists met most often among the latest likes.
        val artists = latest.flatMap { t -> t.artists.map { it.id } }.filter { it.isNotEmpty() && it.all(Char::isDigit) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(40).map { it.key }
        val since = System.currentTimeMillis() - 183L * 86_400_000
        val gate = Semaphore(8)
        val found = coroutineScope {
            artists.map { id -> async { gate.withPermit { runCatching { app.api.artistReleases(id) }.getOrDefault(emptyList()) } } }.awaitAll()
        }.flatten().filter { (it.released ?: 0L) >= since }.distinctBy { it.id }.sortedByDescending { it.released ?: 0L }
        releases = key to found
        return found
    }
}

private val releaseDay = java.text.SimpleDateFormat("d MMMM", java.util.Locale.forLanguageTag("ru"))
fun releaseLine(a: Album): String =
    listOfNotNull(a.artistLine.ifEmpty { null }, a.released?.let { releaseDay.format(java.util.Date(it)) }).joinToString(" · ")

// ---- Главная ----------------------------------------------------------------------------------
/** As in Apple Music: shelves that show a part, each title opens everything. */
@Composable
fun HomeScreen(nav: NavController) {
    val app = App.instance
    val account by app.auth.account.collectAsState()
    val likes by app.likes.collectAsState()
    val uid = account?.uid
    val (liked, retryLiked) = rememberLoad("likes", uid, likes.size, cache = "home") { uid?.let { HomeData.likes(it) } ?: emptyList() }
    val (releases, retryReleases) = rememberLoad("releases", uid, likes.size, cache = "home") { uid?.let { HomeData.releases(it) } ?: emptyList() }
    val (fresh, retryFresh) = rememberLoad("new-releases", cache = "home") { HomeData.newReleases() }
    val (chart, retryChart) = rememberLoad("chart", cache = "home") { HomeData.chart() }
    val (playlists, retryPlaylists) = rememberLoad("popular-playlists", cache = "home") { HomeData.playlists() }
    val (listening, retryListening) = rememberLoad("listening", cache = "home") { HomeData.listening() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("YaMUC", color = Accent, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Text(account?.let { "Привет, ${it.name.ifEmpty { it.login }}" } ?: "Яндекс Музыка без цензуры", color = Muted)
                }
                IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Filled.Settings, "Настройки") }
            }
        }
        if (account == null) item { Spacer(Modifier.height(16.dp)); LoginCard(nav) }
        else {
            item { ShelfTitle("Мне нравится") { nav.navigate("likes") } }
            item {
                Shelf(liked, retryLiked) { list ->
                    if (list.isEmpty()) ShelfNote("Отмечайте треки сердечком — они появятся здесь")
                    else TrackShelf(list.take(20), nav) { app.player.play(list, it) }
                }
            }
            item { ShelfTitle("Новинки ваших артистов") { nav.navigate("releases") } }
            item {
                Shelf(releases, retryReleases) { list ->
                    if (list.isEmpty()) ShelfNote("За полгода у ваших артистов ничего не вышло")
                    else AlbumShelf(list.take(12), nav)
                }
            }
            // Tracks in the style of the artists the listener likes.
            item { InStyleSection(uid ?: "", likes.size, nav) }
        }
        item { ShelfTitle("Чарт") { nav.navigate("chart") } }
        item { Shelf(chart, retryChart) { list -> TrackShelf(list.take(20), nav, numbered = true) { app.player.play(list, it) } } }
        item { ShelfTitle("Новые релизы") { nav.navigate("new-releases") } }
        item { Shelf(fresh, retryFresh) { list -> AlbumShelf(list.take(12), nav) } }
        item { ShelfTitle("Популярные плейлисты") { nav.navigate("popular-playlists") } }
        item { Shelf(playlists, retryPlaylists) { list -> PlaylistShelf(list.take(12), nav) } }
        item { ShelfTitle("Все слушают") { nav.navigate("listening") } }
        item { Shelf(listening, retryListening) { list -> AlbumShelf(list.take(12), nav, withDate = false) } }
    }
}

@Composable
private fun <T> Shelf(load: Load<T>, retry: () -> Unit, content: @Composable (T) -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 80.dp)) {
        when (load) {
            is Load.Ready -> content(load.value)
            is Load.Failed -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudOff, null, tint = Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(load.message, color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = retry) { Text("Повторить", color = Accent) }
            }
            Load.Loading -> androidx.compose.material3.CircularProgressIndicator(color = Accent, strokeWidth = 2.dp,
                modifier = Modifier.align(Alignment.Center).size(28.dp))
        }
    }
}

/** «Title ›»: the whole title opens the full list. */
@Composable
private fun ShelfTitle(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.padding(start = 12.dp, top = 22.dp, bottom = 6.dp).pressScale(interaction, 0.96f).clip(RoundedCornerShape(10.dp))
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick).semantics { role = Role.Button }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Открыть всё", tint = Muted, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun ShelfNote(text: String) {
    Text(text, color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/** Tracks four to a column; the columns snap sideways and the next one peeks in, as in Apple Music. */
@Composable
private fun TrackShelf(tracks: List<Track>, nav: NavController, numbered: Boolean = false, onPlay: (Int) -> Unit) {
    val columns = tracks.indices.chunked(4)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columnWidth = maxWidth - 56.dp
        val state = rememberLazyListState()
        LazyRow(state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(columns, key = { it.first() }) { column ->
                Column(Modifier.width(columnWidth)) {
                    column.forEach { i ->
                        ShelfRow(tracks[i], nav, if (numbered) i + 1 else null) { onPlay(i) }
                        if (i != column.last()) HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(start = if (numbered) 86.dp else 58.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(track: Track, nav: NavController, number: Int?, onPlay: () -> Unit) {
    val app = App.instance
    val now by app.player.state.collectAsState()
    val current = now.track?.id == track.id
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().pressScale(interaction, 0.98f).clip(RoundedCornerShape(8.dp))
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = track.playable, onClick = onPlay).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) Text(number.toString(), color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(28.dp))
        Box(contentAlignment = Alignment.Center) {
            Cover(track.coverUri, 48.dp, radius = 6.dp)
            if (current) Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                EqualizerBars(now.playing, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.fullTitle, color = if (current) Accent else Color.White.copy(alpha = if (track.playable) 1f else 0.4f), fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.inBase) { UncensoredMark(); Spacer(Modifier.width(5.dp)) }
                Text(track.artistLine, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TrackMenu(track, nav)
    }
}

/** «В стиле»: a chip for each of the artists the listener likes most (the title rides in front of them) and,
 *  under the one picked, popular tracks of the artists alike. */
@Composable
private fun InStyleSection(uid: String, likeCount: Int, nav: NavController) {
    val app = App.instance
    val (artists, retry) = rememberLoad("style", uid, likeCount, cache = "home") { if (uid.isEmpty()) emptyList() else HomeData.styleArtists(uid) }
    val list = (artists as? Load.Ready)?.value
    if (artists is Load.Ready && list.isNullOrEmpty()) return
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.padding(top = 22.dp)) {
        if (list == null) { Shelf(artists, retry) {}; return@Column }
        val sel = list.firstOrNull { it.id == picked } ?: list.first()
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            item { Text("В стиле", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(end = 4.dp)) }
            items(list, key = { it.id }) { a -> StyleChip(a, a.id == sel.id) { picked = a.id } }
        }
        Spacer(Modifier.height(12.dp))
        val (tracks, retryTracks) = rememberLoad("instyle", sel.id, cache = "home") { HomeData.tracksInStyle(sel.id) }
        Box(Modifier.heightIn(min = 200.dp)) {
            androidx.compose.animation.Crossfade(tracks, label = "instyle") { t ->
                Shelf(t, retryTracks) { found ->
                    if (found.isEmpty()) ShelfNote("Похожих исполнителей не нашлось")
                    else {
                        val state = rememberLazyListState()
                        LazyRow(state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(found, key = { _, x -> x.id }) { i, x -> Tile(x.fullTitle, x.artistLine, x.coverUri, size = 140.dp) { app.player.play(found, i) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleChip(artist: Artist, on: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(interaction, 0.95f).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (on) 0.16f else 0.06f))
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick).semantics { role = Role.Button }
            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(artist.coverUri, 26.dp, round = true, fallback = androidx.compose.material.icons.Icons.Filled.Person)
        Spacer(Modifier.width(7.dp))
        Text(artist.name, fontSize = 14.sp, maxLines = 1, color = if (on) Color.White else Muted,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Big album covers in a row. */
@Composable
private fun AlbumShelf(albums: List<Album>, nav: NavController, withDate: Boolean = true) {
    val state = rememberLazyListState()
    LazyRow(state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { a ->
            Tile(a.title, if (withDate) releaseLine(a) else a.artistLine, a.coverUri, size = 160.dp) { nav.navigate("album/${a.id}") }
        }
    }
}

/** Big playlist covers in a row. */
@Composable
private fun PlaylistShelf(playlists: List<Playlist>, nav: NavController) {
    val state = rememberLazyListState()
    LazyRow(state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(playlists, key = { it.uid + ":" + it.kind }) { p -> Tile(p.title, null, p.coverUri, size = 160.dp) { nav.navigate("playlist/${p.uid}/${p.kind}") } }
    }
}

// ---- Full lists -------------------------------------------------------------------------------
@Composable
fun ChartScreen(nav: NavController) {
    val app = App.instance
    val (load, retry) = rememberLoad("chart", cache = "home") { HomeData.chart() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Чарт", nav)
        LoadBox(load, retry) { tracks ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t -> TrackRow(t, nav, number = i + 1, index = i) { app.player.play(tracks, i) } }
            }
        }
    }
}

/** Everything new from the artists the listener likes. */
@Composable
fun ReleasesScreen(nav: NavController) {
    val app = App.instance
    val account by app.auth.account.collectAsState()
    val (load, retry) = rememberLoad("releases", account?.uid, cache = "home") {
        HomeData.releases(account?.uid ?: throw IllegalStateException("Войдите через Яндекс ID"))
    }
    AlbumGrid("Новинки ваших артистов", "За полгода у ваших артистов ничего не вышло", load, retry, nav)
}

@Composable
fun NewReleasesScreen(nav: NavController) {
    val (load, retry) = rememberLoad("new-releases", cache = "home") { HomeData.newReleases() }
    AlbumGrid("Новые релизы", "Новых релизов нет", load, retry, nav)
}

@Composable
fun ListeningScreen(nav: NavController) {
    val (load, retry) = rememberLoad("listening", cache = "home") { HomeData.listening() }
    AlbumGrid("Все слушают", "Список пуст", load, retry, nav, withDate = false)
}

@Composable
fun PopularPlaylistsScreen(nav: NavController) {
    val (load, retry) = rememberLoad("popular-playlists", cache = "home") { HomeData.playlists() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Популярные плейлисты", nav)
        LoadBox(load, retry) { list ->
            Grid(list, key = { it.uid + ":" + it.kind }, title = { it.title }, subtitle = { "" }, cover = { it.coverUri },
                fallback = Icons.Filled.Album) { nav.navigate("playlist/${it.uid}/${it.kind}") }
        }
    }
}

@Composable
private fun AlbumGrid(title: String, empty: String, load: Load<List<Album>>, retry: () -> Unit, nav: NavController, withDate: Boolean = true) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title, nav)
        LoadBox(load, retry) { albums ->
            if (albums.isEmpty()) Message(Icons.Filled.Album, empty)
            else Grid(albums, key = { it.id }, title = { it.title }, subtitle = { if (withDate) releaseLine(it) else it.artistLine },
                cover = { it.coverUri }, fallback = Icons.Filled.Album) { nav.navigate("album/${it.id}") }
        }
    }
}

/** Two covers to a row, with a title and a line under each. */
@Composable
private fun <T> Grid(list: List<T>, key: (T) -> Any, title: (T) -> String, subtitle: (T) -> String, cover: (T) -> String?,
                     fallback: androidx.compose.ui.graphics.vector.ImageVector, onOpen: (T) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(list, key = key) { x ->
            val interaction = remember { MutableInteractionSource() }
            Column(Modifier.pressScale(interaction, 0.95f).clickable(interaction, null) { onOpen(x) }) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) { Cover(cover(x), maxWidth, radius = 10.dp, fallback = fallback) }
                Spacer(Modifier.height(6.dp))
                Text(title(x), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (subtitle(x).isNotEmpty()) Text(subtitle(x), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Muted)
            }
        }
    }
}
