package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.SearchResult
import io.github.mag1c3r.ymuc.client.data.Track
import kotlinx.coroutines.delay

private val app get() = App.instance

// ---- Главная ----------------------------------------------------------------------------------
@Composable
fun HomeScreen(nav: NavController) {
    val account by app.auth.account.collectAsState()
    val (chart, retry) = rememberLoad("chart") { app.restore.fixAll(app.api.chart()) }
    val chartReady = androidx.compose.runtime.remember(chart is Load.Ready) { android.os.SystemClock.uptimeMillis() }
    androidx.compose.runtime.CompositionLocalProvider(LocalAppearStart provides chartReady) {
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
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile("Мне нравится", Icons.Filled.Favorite, Modifier.weight(1f)) { nav.navigate(if (account != null) "likes" else "login") }
                QuickTile("Скачанные", Icons.Filled.DownloadForOffline, Modifier.weight(1f)) { nav.navigate("downloads") }
                QuickTile("База мода", Icons.Filled.SettingsBackupRestore, Modifier.weight(1f)) { nav.navigate("base") }
            }
        }
        item { WaveCard() }
        if (account == null) item { LoginCard(nav) }
        item { SectionTitle("Чарт") }
        when (val c = chart) {
            is Load.Ready -> itemsIndexed(c.value.take(50), key = { _, t -> "c" + t.id }) { i, t -> TrackRow(t, nav, number = i + 1) { app.player.play(c.value, i) } }
            is Load.Failed -> item { Message(Icons.Filled.CloudOff, c.message, "Повторить", retry) }
            Load.Loading -> item { SkeletonList(6) }
        }
    }
    }
}

@Composable
private fun QuickTile(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(modifier.pressScale(interaction, 0.93f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1C1C1C))
        .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick).padding(14.dp)) {
        Icon(icon, null, tint = Accent)
        Spacer(Modifier.height(10.dp))
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun LoginCard(nav: NavController) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF2A2510), Color(0xFF1A1A1A)))).padding(16.dp)) {
        Text("Войдите через Яндекс ID", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Spacer(Modifier.height(4.dp))
        Text("Без входа треки Яндекса играют 30 секунд. С подпиской Плюс — целиком, и их можно скачать. Восстановленные треки играют целиком всегда.",
            color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = { nav.navigate("login") }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) { Text("Войти") }
    }
}

// ---- Поиск ----------------------------------------------------------------------------------
@Composable
fun SearchScreen(nav: NavController) {
    var query by rememberSaveable { mutableStateOf("") }
    var debounced by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { delay(350); debounced = query.trim() }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it.take(160) }, singleLine = true,
            placeholder = { Text("Трек, альбом, исполнитель") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") } },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        if (debounced.isEmpty()) { SearchHistory(nav); return }
        val (result, retry) = rememberLoad(debounced) { search(debounced) }
        LoadBox(result, retry) { r -> SearchResults(r, nav) }
    }
}

/** With no query: the tracks played from search results, or a hint while there are none. */
@Composable
private fun SearchHistory(nav: NavController) {
    val history by app.searchHistory.collectAsState()
    if (history.isEmpty()) { Message(Icons.Filled.Search, "Найдите что угодно — в том числе треки, которые Яндекс убрал из поиска"); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        item { SectionTitle("История поиска", "Очистить") { app.clearSearchHistory() } }
        itemsIndexed(history, key = { _, t -> "h" + t.id }) { i, t ->
            TrackRow(t, nav, index = i, onRemove = { app.removeFromSearchHistory(t.id) }) { app.player.play(history, i) }
        }
    }
}

/** Yandex's results plus tracks of the mod's base that Yandex left out (they go first). */
private suspend fun search(q: String): SearchResult {
    val r = app.api.search(q)
    val tracks = app.restore.fixAll(r.tracks)
    val extra = app.restore.extraSearchTracks(q, tracks.map { it.id }.toSet(), app.api)
    return r.copy(tracks = extra + tracks)
}

@Composable
private fun SearchResults(r: SearchResult, nav: NavController) {
    if (r.tracks.isEmpty() && r.albums.isEmpty() && r.artists.isEmpty() && r.playlists.isEmpty()) { Message(Icons.Filled.Search, "Ничего не найдено"); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        if (r.artists.isNotEmpty()) {
            item { SectionTitle("Исполнители") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(r.artists, key = { it.id }) { a -> Tile(a.name, null, a.coverUri, 110.dp, round = true) { nav.navigate("artist/${a.id}") } }
                }
            }
        }
        if (r.tracks.isNotEmpty()) {
            item { SectionTitle("Треки") }
            itemsIndexed(r.tracks, key = { _, t -> "t" + t.id }) { i, t ->
                TrackRow(t, nav, index = i) { app.player.play(r.tracks, i); if (t.playable) app.addToSearchHistory(t) }
            }
        }
        if (r.albums.isNotEmpty()) {
            item { SectionTitle("Альбомы") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(r.albums, key = { it.id }) { a -> Tile(a.title, listOfNotNull(a.artistLine.ifEmpty { null }, a.year?.toString()).joinToString(" · "), a.coverUri) { nav.navigate("album/${a.id}") } }
                }
            }
        }
        if (r.playlists.isNotEmpty()) {
            item { SectionTitle("Плейлисты") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(r.playlists, key = { it.uid + ":" + it.kind }) { p -> Tile(p.title, p.owner, p.coverUri) { nav.navigate("playlist/${p.uid}/${p.kind}") } }
                }
            }
        }
    }
}

// ---- Альбом, артист, плейлист -------------------------------------------------------------------
@Composable
private fun PlayButtons(tracks: List<Track>) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { app.player.play(tracks, tracks.indexOfFirst { it.playable }.coerceAtLeast(0)) }, enabled = tracks.any { it.playable },
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
            Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Слушать")
        }
        OutlinedButton(onClick = { val s = tracks.filter { it.playable }.shuffled(); app.player.play(s, 0) }, enabled = tracks.any { it.playable }) {
            Icon(Icons.Filled.Shuffle, null, tint = Accent)
        }
        val saved by app.downloads.tracks.collectAsState()
        if (tracks.any { t -> t.playable && saved.none { it.id == t.id } }) OutlinedButton(onClick = { app.downloads.downloadAll(tracks) }, enabled = tracks.any { it.playable }) {
            Icon(Icons.Filled.Download, null, tint = Accent); Spacer(Modifier.width(4.dp)); Text("Скачать", color = Color.White)
        }
    }
}

@Composable
private fun BigHeader(cover: String?, title: String, subtitle: String, round: Boolean = false, list: androidx.compose.foundation.lazy.LazyListState? = null, onSubtitle: (() -> Unit)? = null) {
    // The cover pops in, then drifts up, shrinks and fades as the list scrolls over it.
    val pop = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0.85f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 300f)) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(cover, 220.dp, radius = 12.dp, round = round, modifier = Modifier.graphicsLayer {
            val off = if (list != null && list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 0f
            val f = (off / 700f).coerceIn(0f, 1f)
            translationY = off * 0.45f
            scaleX = pop.value * (1f - f * 0.25f); scaleY = scaleX
            alpha = 1f - f * 0.9f
        })
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) Text(subtitle, color = if (onSubtitle != null) Accent else Muted,
            modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp).let { if (onSubtitle != null) it.clickable(onClick = onSubtitle) else it }, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlbumScreen(nav: NavController, id: String) {
    val (load, retry) = rememberLoad(id) { app.restore.fillAlbum(app.api.album(id), app.api) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("", nav)
        LoadBox(load, retry) { album ->
            val tracks = album.tracks
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = ListPadding) {
                item {
                    BigHeader(album.coverUri, album.title, listOfNotNull(album.artistLine.ifEmpty { null }, album.year?.toString()).joinToString(" · "), list = list,
                        onSubtitle = album.artists.firstOrNull()?.let { a -> { nav.navigate("artist/${a.id}") } })
                }
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t -> TrackRow(t, nav, number = i + 1, showCover = false) { app.player.play(tracks, i) } }
            }
        }
    }
}

@Composable
fun ArtistScreen(nav: NavController, id: String) {
    val (load, retry) = rememberLoad(id) {
        val page = app.api.artist(id)
        page.copy(popular = app.restore.fillArtist(id, page.popular, app.api))
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("", nav)
        LoadBox(load, retry) { page ->
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = ListPadding) {
                item { BigHeader(page.artist.coverUri, page.artist.name, "", round = true, list = list) }
                item { PlayButtons(page.popular) }
                item { SectionTitle("Популярные треки", "Все") { nav.navigate("artist-tracks/$id") } }
                itemsIndexed(page.popular, key = { _, t -> "p" + t.id }) { i, t -> TrackRow(t, nav, index = i) { app.player.play(page.popular, i) } }
                if (page.albums.isNotEmpty()) {
                    item { SectionTitle("Альбомы") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(page.albums, key = { it.id }) { a -> Tile(a.title, a.year?.toString(), a.coverUri) { nav.navigate("album/${a.id}") } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistTracksScreen(nav: NavController, id: String) {
    val (load, retry) = rememberLoad(id) { app.restore.fillArtist(id, app.api.artistTracks(id, 0, 100), app.api) }
    TrackListScreen(nav, "Все треки", load, retry)
}

@Composable
fun PlaylistScreen(nav: NavController, uid: String, kind: String) {
    val (load, retry) = rememberLoad(uid, kind) { val (p, t) = app.api.playlist(uid, kind); p to app.restore.fixAll(t) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("", nav)
        LoadBox(load, retry) { (p, tracks) ->
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = ListPadding) {
                item { BigHeader(p.coverUri, p.title, p.owner.orEmpty(), list = list) }
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t -> TrackRow(t, nav, index = i) { app.player.play(tracks, i) } }
            }
        }
    }
}

@Composable
fun TrackListScreen(nav: NavController, title: String, load: Load<List<Track>>, retry: () -> Unit, empty: String = "Здесь пока пусто") {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title, nav)
        LoadBox(load, retry) { tracks ->
            if (tracks.isEmpty()) Message(Icons.Filled.LibraryMusic, empty)
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
                item { PlayButtons(tracks) }
                itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t -> TrackRow(t, nav, index = i) { app.player.play(tracks, i) } }
            }
        }
    }
}

// ---- Коллекция ----------------------------------------------------------------------------------
@Composable
fun CollectionScreen(nav: NavController) {
    val account by app.auth.account.collectAsState()
    val likes by app.likes.collectAsState()
    val downloads by app.downloads.tracks.collectAsState()
    val (playlists, retry) = rememberLoad(account?.uid) { account?.uid?.let { app.api.playlists(it) } ?: emptyList() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
        item { ScreenHeader("Коллекция", null) { IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Filled.Settings, "Настройки") } } }
        if (account == null) item { LoginCard(nav); Spacer(Modifier.height(8.dp)) }
        else item { EntryRow(Icons.Filled.Favorite, "Мне нравится", "${tracksWord(likes.size)}") { nav.navigate("likes") } }
        item { EntryRow(Icons.Filled.DownloadForOffline, "Скачанные", "${tracksWord(downloads.size)} · играют без интернета") { nav.navigate("downloads") } }
        item { EntryRow(Icons.Filled.SettingsBackupRestore, "База мода", "Треки, которые Яндекс заблокировал") { nav.navigate("base") } }
        if (account != null) {
            item { SectionTitle("Плейлисты") }
            when (val p = playlists) {
                is Load.Ready -> items(p.value, key = { it.uid + ":" + it.kind }) { pl ->
                    Row(Modifier.fillMaxWidth().clickable { nav.navigate("playlist/${pl.uid}/${pl.kind}") }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(pl.coverUri, 56.dp, fallback = Icons.Filled.QueueMusic)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${tracksWord(pl.trackCount)}", color = Muted, fontSize = 13.sp)
                        }
                    }
                }
                is Load.Failed -> item { Text(p.message, color = Muted, modifier = Modifier.clickable(onClick = retry).padding(16.dp)) }
                Load.Loading -> item { Text("Загрузка…", color = Muted, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
private fun EntryRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().pressScale(interaction, 0.97f).clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1F1F1F)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Accent) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun LikesScreen(nav: NavController) {
    val account by app.auth.account.collectAsState()
    val likes by app.likes.collectAsState()
    val (load, retry) = rememberLoad(account?.uid, likes.size) {
        val uid = account?.uid ?: throw IllegalStateException("Войдите через Яндекс ID")
        app.restore.fixAll(app.api.tracks(app.api.likedIds(uid)))
    }
    TrackListScreen(nav, "Мне нравится", load, retry)
}

@Composable
fun DownloadsScreen(nav: NavController) {
    val tracks by app.downloads.tracks.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Скачанные", nav)
        if (tracks.isEmpty()) { Message(Icons.Filled.DownloadForOffline, "Скачайте треки через ⋮ или кнопку «Скачать» в альбоме — они будут играть без интернета"); return }
        Text("${tracksWord(tracks.size)} · ${formatSize(app.downloads.totalSize())} · хранятся только в приложении", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
            item { PlayButtons(tracks) }
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t -> TrackRow(t, nav, index = i) { app.player.play(tracks, i) } }
        }
    }
}

/** The mod's base: tracks Yandex blocked, playable here in full. */
@Composable
fun BaseScreen(nav: NavController) {
    val mod by app.restore.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var debounced by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { delay(300); debounced = query.trim() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("База мода", nav)
        OutlinedTextField(
            value = query, onValueChange = { query = it.take(160) }, singleLine = true,
            placeholder = { Text("Трек, артист или ID") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            shape = RoundedCornerShape(14.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (!mod.enabled) { Message(Icons.Filled.SettingsBackupRestore, if (mod.loaded) "Антицензура выключена" else "Загрузка базы…", if (mod.loaded) "Настройки" else null) { nav.navigate("settings") }; return }
        if (debounced.isEmpty()) { Message(Icons.Filled.SettingsBackupRestore, "В базе ${tracksWord(mod.count)}, которые Яндекс заблокировал. Найдите нужный по названию или артисту."); return }
        val (load, retry) = rememberLoad(debounced, mod.count) { app.restore.hitsAsTracks(app.restore.search(debounced), app.api) }
        LoadBox(load, retry) { tracks ->
            if (tracks.isEmpty()) Message(Icons.Filled.Search, "Ничего не найдено")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = ListPadding) {
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t -> TrackRow(t, nav, index = i) { app.player.play(tracks, i) } }
            }
        }
    }
}
