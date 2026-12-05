package io.github.mag1c3r.ymuc.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.mag1c3r.ymuc.client.ui.Accent
import io.github.mag1c3r.ymuc.client.ui.AlbumScreen
import io.github.mag1c3r.ymuc.client.ui.AppColors
import io.github.mag1c3r.ymuc.client.ui.ArtistScreen
import io.github.mag1c3r.ymuc.client.ui.ArtistTracksScreen
import io.github.mag1c3r.ymuc.client.ui.BaseScreen
import io.github.mag1c3r.ymuc.client.ui.CollectionScreen
import io.github.mag1c3r.ymuc.client.ui.DownloadsScreen
import io.github.mag1c3r.ymuc.client.ui.EqualizerScreen
import io.github.mag1c3r.ymuc.client.ui.UpdateBanner
import io.github.mag1c3r.ymuc.client.ui.UpdateBus
import io.github.mag1c3r.ymuc.client.ui.UpdateOffer
import androidx.compose.ui.graphics.graphicsLayer
import io.github.mag1c3r.ymuc.client.ui.FullPlayer
import io.github.mag1c3r.ymuc.client.ui.HomeScreen
import io.github.mag1c3r.ymuc.client.ui.LikesScreen
import io.github.mag1c3r.ymuc.client.ui.LoginScreen
import io.github.mag1c3r.ymuc.client.ui.MiniPlayer
import io.github.mag1c3r.ymuc.client.ui.Muted
import io.github.mag1c3r.ymuc.client.ui.PlaylistScreen
import io.github.mag1c3r.ymuc.client.ui.SearchScreen
import io.github.mag1c3r.ymuc.client.ui.SettingsScreen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mag1c3r.ymuc.client.ui.Backdrop
import io.github.mag1c3r.ymuc.client.ui.LocalBarInset
import io.github.mag1c3r.ymuc.client.ui.backdropSource
import io.github.mag1c3r.ymuc.client.ui.glass
import io.github.mag1c3r.ymuc.client.ui.rememberBackdrop

class MainActivity : ComponentActivity() {
    private lateinit var updater: Updater
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        updater = Updater(this)
        App.instance.player.connect()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        var pending: Updater.Release? = null
        val listener = object : Updater.Listener {
            override fun available(r: Updater.Release) {
                pending = r
                UpdateBus.progress.value = null
                UpdateBus.offer.value = UpdateOffer(r.version, BuildConfig.VERSION_NAME, Updater.notes(r))
            }
            override fun progress(fraction: Float) { UpdateBus.progress.value = fraction }
            override fun finished(error: String?) { UpdateBus.progress.value = if (error == null) 1f else null }
        }
        updater.setListener(listener)
        // The banner shows at once when an earlier check already found a newer version.
        updater.cached()?.let { if (UpdateBus.offer.value == null) listener.available(it) }
        setContent {
            MaterialTheme(colorScheme = AppColors) {
                Root(onCheckUpdates = { updater.check(true) }, onUpdate = { pending?.let { UpdateBus.progress.value = 0f; updater.download(it) } })
            }
        }
        updater.check(false)
    }
}

// The same drawings as on iPhone (Assets.xcassets/tab-*.imageset).
private data class Tab(val route: String, val title: String, val icon: Int)
private val tabs = listOf(Tab("home", "Главная", R.drawable.ic_tab_home), Tab("search", "Поиск", R.drawable.ic_tab_search), Tab("collection", "Коллекция", R.drawable.ic_tab_collection))

private val SETTINGS_ROUTES = setOf("settings", "equalizer", "whatsnew")

@Composable
private fun Root(onCheckUpdates: () -> Unit, onUpdate: () -> Unit) {
    val app = App.instance
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val now by app.player.state.collectAsState()
    val error by app.player.error.collectAsState()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(error) { error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); app.player.clearError() } }
    val route = entry?.destination?.route
    Box(Modifier.fillMaxSize()) {
        val backdrop = rememberBackdrop()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                // Floating liquid glass: the screens scroll on under the mini player and the tabs.
                if (route != "login") Column(
                    Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MiniPlayer(onOpen = { playerOpen = true }, modifier = Modifier.glass(backdrop, 22.dp))
                    // Settings and the screens opened from them sit above the tabs, so the tabs hide there:
                    // with settings open inside one tab, switching tabs was confusing. Back returns.
                    AnimatedVisibility(route !in SETTINGS_ROUTES, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                        val current = tabs.indexOfFirst { t -> entry?.destination?.hierarchy?.any { it.route == t.route } == true }
                        GlassTabs(backdrop, current) { i ->
                            nav.navigate(tabs[i].route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true; restoreState = true
                            }
                        }
                    }
                }
            },
        ) { padding ->
            CompositionLocalProvider(LocalBarInset provides padding.calculateBottomPadding()) {
            NavHost(
                nav, startDestination = "home",
                modifier = Modifier.padding(top = padding.calculateTopPadding(), bottom = if (route == "login") padding.calculateBottomPadding() else 0.dp)
                    .backdropSource(backdrop),
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(280)) { it / 8 } },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(280)) { it / 8 } },
            ) {
                composable("home") { HomeScreen(nav) }
                composable("search") { SearchScreen(nav) }
                composable("collection") { CollectionScreen(nav) }
                composable("likes") { LikesScreen(nav) }
                composable("downloads") { DownloadsScreen(nav) }
                composable("base") { BaseScreen(nav) }
                composable("settings") { SettingsScreen(nav, onCheckUpdates) }
                composable("equalizer") { EqualizerScreen(nav) }
                composable("whatsnew") { io.github.mag1c3r.ymuc.client.ui.WhatsNewScreen(nav) }
                composable("login") { LoginScreen(nav) }
                composable("album/{id}") { AlbumScreen(nav, it.arguments?.getString("id").orEmpty()) }
                composable("artist/{id}") { ArtistScreen(nav, it.arguments?.getString("id").orEmpty()) }
                composable("artist-tracks/{id}") { ArtistTracksScreen(nav, it.arguments?.getString("id").orEmpty()) }
                composable("playlist/{uid}/{kind}") { PlaylistScreen(nav, it.arguments?.getString("uid").orEmpty(), it.arguments?.getString("kind").orEmpty()) }
            }
            }
        }
        AnimatedVisibility(
            visible = playerOpen && now.track != null,
            enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(280)) { it } + fadeOut(tween(280, 100)),
        ) {
            FullPlayer(nav, onClose = { playerOpen = false })
        }
        UpdateBanner(onUpdate)
    }
}

@Composable
private fun GlassTabs(backdrop: Backdrop, selected: Int, onSelect: (Int) -> Unit) {
    // The yellow pill slides to the chosen tab; off the tab screens (an album, say) it fades out where it was.
    var last by remember { mutableIntStateOf(maxOf(selected, 0)) }
    if (selected >= 0) last = selected
    val pillAlpha by animateFloatAsState(if (selected >= 0) 1f else 0f, tween(200), label = "pill-alpha")
    BoxWithConstraints(Modifier.fillMaxWidth().height(58.dp).glass(backdrop, 29.dp).padding(5.dp)) {
        val w = maxWidth / tabs.size
        val x by animateDpAsState(w * last, spring(dampingRatio = 0.72f, stiffness = 420f), label = "pill-x")
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().graphicsLayer { alpha = pillAlpha }.clip(CircleShape).background(Accent))
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                val on = i == selected
                val tint by animateColorAsState(if (on) Color.Black else Color(0xFFBDBDBD), tween(200), label = "tab-tint")
                // The chosen tab's icon hops a little.
                val hop = remember { Animatable(0f) }
                LaunchedEffect(on) { if (on) { hop.snapTo(1f); hop.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 380f)) } }
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .clickable(onClickLabel = tab.title, role = Role.Tab) { onSelect(i) }
                        .semantics { contentDescription = tab.title; this.selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(ImageVector.vectorResource(tab.icon), null, tint = tint,
                        modifier = Modifier.size(24.dp).graphicsLayer { translationY = -hop.value * 8f; scaleX = 1f + hop.value * 0.15f; scaleY = scaleX })
                }
            }
        }
    }
}

private val androidx.navigation.NavDestination.hierarchy get() = generateSequence(this) { it.parent }
