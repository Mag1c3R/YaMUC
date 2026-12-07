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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
    val (liked, retryLiked) = rememberLoad("likes", uid, likes.size) { uid?.let { HomeData.likes(it) } ?: emptyList() }
    val (releases, retryReleases) = rememberLoad("releases", uid, likes.size) { uid?.let { HomeData.releases(it) } ?: emptyList() }
    val (chart, retryChart) = rememberLoad("chart") { app.restore.fixAll(app.api.chart()) }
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
        }
        item { ShelfTitle("Чарт") { nav.navigate("chart") } }
        item { Shelf(chart, retryChart) { list -> TrackShelf(list.take(20), nav, numbered = true) { app.player.play(list, it) } } }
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

/** Big album covers in a row. */
@Composable
private fun AlbumShelf(albums: List<Album>, nav: NavController) {
    val state = rememberLazyListState()
    LazyRow(state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { a -> Tile(a.title, releaseLine(a), a.coverUri, size = 160.dp) { nav.navigate("album/${a.id}") } }
    }
}

// ---- Full lists -------------------------------------------------------------------------------
@Composable
fun ChartScreen(nav: NavController) {
    val app = App.instance
    val (load, retry) = rememberLoad("chart") { app.restore.fixAll(app.api.chart()) }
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
    val (load, retry) = rememberLoad("releases", account?.uid) {
        HomeData.releases(account?.uid ?: throw IllegalStateException("Войдите через Яндекс ID"))
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Новинки ваших артистов", nav)
        LoadBox(load, retry) { albums ->
            if (albums.isEmpty()) Message(Icons.Filled.Album, "За полгода у ваших артистов ничего не вышло")
            else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + LocalBarInset.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(albums, key = { it.id }) { a ->
                    val interaction = remember { MutableInteractionSource() }
                    Column(Modifier.pressScale(interaction, 0.95f).clickable(interaction, null) { nav.navigate("album/${a.id}") }) {
                        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) { Cover(a.coverUri, maxWidth, radius = 10.dp, fallback = Icons.Filled.Album) }
                        Spacer(Modifier.height(6.dp))
                        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(releaseLine(a), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
    }
}
