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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.clipPath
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

/**
 * The tabs as on iPhone (iOS 26). A touch lifts the yellow pill into a large clear lens while the bar swells a little;
 * the lens follows the finger, stretches with speed, squashes against the ends of the capsule (it never sticks out)
 * and magnifies and tints what lies under it. On release it flies to the nearest tab in one move and sinks back into
 * the pill. A tap runs the same flight from the old tab to the new one.
 */
@Composable
private fun GlassTabs(backdrop: Backdrop, selected: Int, onSelect: (Int) -> Unit) {
    var last by remember { mutableIntStateOf(maxOf(selected, 0)) }
    if (selected >= 0) last = selected
    val current by androidx.compose.runtime.rememberUpdatedState(last)
    val select by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val pillAlpha by animateFloatAsState(if (selected >= 0) 1f else 0f, tween(200), label = "pill-alpha")
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lensX = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    val stretch = remember { Animatable(1f) }
    var pressed by remember { mutableStateOf(false) }
    // While a touch or its settling runs, nothing else moves the lens.
    var busy by remember { mutableStateOf(false) }
    var gen by remember { mutableIntStateOf(0) }
    var placed by remember { mutableStateOf(false) }
    val swell by animateFloatAsState(if (pressed) 1.04f else 1f, spring(dampingRatio = 0.72f, stiffness = 440f), label = "bar-swell")

    BoxWithConstraints(Modifier.fillMaxWidth().height(58.dp).graphicsLayer { scaleX = swell; scaleY = swell }.glass(backdrop, 29.dp).padding(5.dp)) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        val bw = with(d) { maxWidth.toPx() }; val bh = with(d) { maxHeight.toPx() }
        val w = bw / tabs.size
        fun slot(i: Int) = w * (i + 0.5f)
        val px = { v: Float -> v * d.density }

        LaunchedEffect(last, busy, bw) {
            if (busy || bw <= 0f) return@LaunchedEffect
            if (!placed) { lensX.snapTo(slot(last)); placed = true }
            else lensX.animateTo(slot(last), spring(dampingRatio = 0.8f, stiffness = 305f))
        }

        /** The lens (or pill) now: centre, width and height, kept inside the capsule. */
        fun frame(): androidx.compose.ui.geometry.Rect {
            val l = lift.value
            val f = squash(lensX.value, (w + px(6f) * l) * stretch.value, bh + px(14f) * l, -px(3f), bw + px(3f))
            return androidx.compose.ui.geometry.Rect(f.first - f.second / 2, bh / 2 - f.third / 2, f.first + f.second / 2, bh / 2 + f.third / 2)
        }
        fun lensPath(r: androidx.compose.ui.geometry.Rect) = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(r, androidx.compose.ui.geometry.CornerRadius(r.height / 2)))
        }

        Box(Modifier.fillMaxSize()
            .pointerInput(bw, bh) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val g = ++gen
                    busy = true; pressed = true
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    scope.launch {
                        if (lift.value == 0f) lensX.snapTo(slot(current))
                        lift.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 685f))
                    }
                    var dragging = false
                    var x = down.position.x
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        x = c.position.x
                        if (!c.pressed) break
                        tracker.addPosition(c.uptimeMillis, c.position)
                        if (!dragging && kotlin.math.abs(c.position.x - down.position.x) > px(6f)) dragging = true
                        if (!dragging) continue
                        c.consume()
                        val to = x.coerceIn(-w * 0.6f, bw + w * 0.6f)
                        val speed = kotlin.math.abs(tracker.calculateVelocity().x) / d.density
                        scope.launch { lensX.animateTo(to, spring(dampingRatio = 0.8f, stiffness = 990f)) }
                        scope.launch { stretch.animateTo(1f + minOf(0.22f, speed / 2600f), spring(dampingRatio = 0.8f, stiffness = 990f)) }
                    }
                    pressed = false
                    val i = (x / w).toInt().coerceIn(0, tabs.size - 1)
                    val tap = !dragging && i != current
                    select(i)
                    // One continuous move: the flight, the stretch of a tap and the sinking each follow the last.
                    scope.launch {
                        if (tap) {
                            stretch.animateTo(1.16f, tween(160, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                            if (gen == g) stretch.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 340f))
                        } else stretch.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = 440f))
                    }
                    scope.launch {
                        lensX.animateTo(slot(i), spring(dampingRatio = 0.8f, stiffness = 305f))
                        if (gen != g) return@launch
                        lift.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 440f))
                        if (gen == g) busy = false
                    }
                }
            }
            // The yellow pill, which the lens grows out of.
            .drawBehind {
                val a = (1f - lift.value) * pillAlpha
                if (a > 0f) { val r = frame(); drawRoundRect(Accent, r.topLeft, r.size, androidx.compose.ui.geometry.CornerRadius(r.height / 2), alpha = a) }
            },
        ) {
            // Grey icons, with the lens cut out of them.
            TabIcons(
                { i -> if (i == selected) androidx.compose.ui.graphics.lerp(Color.Black, Color(0xFFBDBDBD), lift.value) else Color(0xFFBDBDBD) },
                Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent()
                    if (lift.value > 0f) { val r = frame(); drawPath(lensPath(r), Color.Black, alpha = lift.value, blendMode = androidx.compose.ui.graphics.BlendMode.DstOut) }
                },
            )
            // The lens: clear glass with a bright rim and a soft highlight.
            Box(Modifier.fillMaxSize().drawBehind {
                val l = lift.value
                if (l <= 0f) return@drawBehind
                val r = frame(); val path = lensPath(r)
                drawRoundRect(Color.Black, r.topLeft + androidx.compose.ui.geometry.Offset(0f, px(3f)), r.size,
                    androidx.compose.ui.geometry.CornerRadius(r.height / 2), alpha = 0.18f * l)
                drawPath(path, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0DFFFFFF)), r.top, r.bottom), alpha = l)
                drawPath(path, androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x40FFFFFF), Color.Transparent),
                    androidx.compose.ui.geometry.Offset(r.left + r.width * 0.12f, r.top + r.height * 0.05f), maxOf(r.width * 0.55f, px(60f))), alpha = l)
                drawPath(path, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xBFFFFFFF), Color(0x1AFFFFFF), Color(0x80FFFFFF)), r.topLeft, r.bottomRight),
                    alpha = l, style = androidx.compose.ui.graphics.drawscope.Stroke(px(1.2f)))
            })
            // Under the lens the icons are yellow and magnified.
            TabIcons(
                { Accent },
                Modifier.drawWithContent {
                    if (lift.value > 0f) clipPath(lensPath(frame())) { this@drawWithContent.drawContent() }
                }.graphicsLayer {
                    alpha = lift.value; scaleX = 1.2f; scaleY = 1.2f
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (bw > 0f) frame().center.x / bw else 0.5f, 0.5f)
                },
                decorative = true,
            )
        }
        // For TalkBack: each tab is a button of its own.
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                Box(Modifier.weight(1f).fillMaxHeight().semantics {
                    contentDescription = tab.title; this.selected = i == selected; role = Role.Tab
                    onClick(tab.title) { select(i); true }
                })
            }
        }
    }
}

@Composable
private fun TabIcons(tint: (Int) -> Color, modifier: Modifier, decorative: Boolean = true) {
    Row(modifier.fillMaxSize().clearAndSetSemantics {}) {
        tabs.forEachIndexed { i, tab ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Icon(ImageVector.vectorResource(tab.icon), null, tint = tint(i), modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * Keeps a lens centred at [x] inside lo..hi. Where it would stick out, its outer edge stays on the bound and it gets
 * narrower by how far the finger pushes on (down to 60%), bulging up and down a little. Returns centre, width, height.
 */
private fun squash(x: Float, width: Float, height: Float, lo: Float, hi: Float): Triple<Float, Float, Float> {
    val over = maxOf(lo - (x - width / 2), (x + width / 2) - hi, 0f)
    if (over <= 0f) return Triple(x, width, height)
    val w = maxOf(width * 0.6f, width - over * 0.85f)
    val squeeze = 1f - w / width
    return Triple(if (x < (lo + hi) / 2) lo + w / 2 else hi - w / 2, w, height * (1f + squeeze * 0.2f))
}

private val androidx.navigation.NavDestination.hierarchy get() = generateSequence(this) { it.parent }
