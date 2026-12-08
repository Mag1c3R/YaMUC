package io.github.mag1c3r.ymuc.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import io.github.mag1c3r.ymuc.client.ui.Backdrop
import io.github.mag1c3r.ymuc.client.ui.LocalBarInset
import io.github.mag1c3r.ymuc.client.ui.backdropSource
import io.github.mag1c3r.ymuc.client.ui.glass
import io.github.mag1c3r.ymuc.client.ui.rememberBackdrop
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.input.nestedscroll.nestedScroll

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
private val tabs = listOf(Tab("wave", "Волна", R.drawable.ic_tab_wave), Tab("home", "Главная", R.drawable.ic_tab_home),
    Tab("collection", "Коллекция", R.drawable.ic_tab_collection), Tab("search", "Поиск", R.drawable.ic_tab_search))
private const val SEARCH_TAB = 3
private val BAR = 58.dp
private val BAR_GAP = 8.dp
private val MINI_HEIGHT = 62.dp

private val SETTINGS_ROUTES = setOf("settings", "equalizer", "whatsnew")

@Composable
private fun Root(onCheckUpdates: () -> Unit, onUpdate: () -> Unit) {
    val app = App.instance
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val now by app.player.state.collectAsState()
    val error by app.player.error.collectAsState()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    // The full player is a card that grows out of the mini player and shrinks back into it, as on iPhone.
    val card = remember { PlayerCardState(if (playerOpen) 1f else 0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun openPlayer() { if (now.track != null && !playerOpen) { playerOpen = true; scope.launch { card.open() } } }
    fun closePlayer() { if (playerOpen) { playerOpen = false; scope.launch { card.close() } } }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(error) { error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); app.player.clearError() } }
    val route = entry?.destination?.route
    // Without internet the app opens the downloaded tracks, which play offline: at start, and when it comes back
    // to the front still offline while on a tab that needs the network. Coming back online moves nothing.
    fun openDownloadsIfOffline() {
        if (app.network.check()) return
        // Before the navigation graph is set there is nowhere to go yet; the start check waits for it.
        val at = nav.currentBackStackEntry?.destination?.route ?: return
        if (at !in listOf("home", "wave", "search")) return
        nav.navigate("collection") { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
        nav.navigate("downloads") { launchSingleTop = true }
    }
    LaunchedEffect(Unit) { nav.currentBackStackEntryFlow.first(); openDownloadsIfOffline() }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { openDownloadsIfOffline(); onPauseOrDispose { } }
    // As in Apple Music: scrolling down with a track on folds the bar into the current tab's circle, the player
    // between it and search; scrolling up (or reaching the top) unfolds it.
    var folded by remember { mutableStateOf(false) }
    val foldable = now.track != null && route !in SETTINGS_ROUTES && route != "login"
    val fold = remember { Animatable(0f) }
    LaunchedEffect(folded && foldable) { fold.animateTo(if (folded && foldable) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 420f)) }
    LaunchedEffect(route) { folded = false }
    val foldPx = with(androidx.compose.ui.platform.LocalDensity.current) { 36.dp.toPx() }
    val scrollWatch = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var run = 0f
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                                      source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                val dy = consumed.y
                if (dy != 0f) {
                    if ((dy < 0f) != (run < 0f)) run = 0f
                    run += dy
                    if (run < -foldPx) folded = true else if (run > foldPx) folded = false
                }
                // Pulled past the top of the list.
                if (available.y > 0f) folded = false
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        val backdrop = rememberBackdrop()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                // Floating liquid glass: the screens scroll on under the mini player and the tabs.
                if (route != "login") BoxWithConstraints(Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).fillMaxWidth()) {
                    val full = maxWidth
                    val p = fold.value
                    val hasTrack = now.track != null
                    // Settings and the screens opened from them sit above the tabs, so the tabs hide there:
                    // with settings open inside one tab, switching tabs was confusing. Back returns.
                    val showTabs = route !in SETTINGS_ROUTES
                    val current = tabs.indexOfFirst { t -> entry?.destination?.hierarchy?.any { it.route == t.route } == true }
                    val view = androidx.compose.ui.platform.LocalView.current
                    fun select(i: Int) {
                        io.github.mag1c3r.ymuc.client.ui.Haptics.tap(view)
                        folded = false
                        nav.navigate(tabs[i].route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true; restoreState = true
                        }
                    }
                    val tabsShown by animateFloatAsState(if (showTabs) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 500f), label = "tabs-shown")
                    val miniPart = if (hasTrack) MINI_HEIGHT + BAR_GAP else 0.dp
                    val height = androidx.compose.ui.unit.lerp(miniPart + BAR * tabsShown, BAR, p).coerceAtLeast(if (hasTrack) BAR else 0.dp)
                    Box(Modifier.fillMaxWidth().height(height)) {
                        if (tabsShown > 0f) GlassTabs(backdrop, current, ::select, fold = p, fullWidth = full, onUnfold = { folded = false },
                            modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = tabsShown; translationY = (1f - tabsShown) * size.height })
                        // Search: its own circle on the right while the bar is folded.
                        if (p > 0f) {
                            val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            val searchHere = current == SEARCH_TAB
                            Box(Modifier.align(Alignment.BottomEnd).size(BAR).graphicsLayer {
                                    alpha = if (searchHere) 0f else p; val s = 0.6f + 0.4f * p; scaleX = s; scaleY = s
                                }.glass(backdrop, BAR / 2).clickable(interaction, null, enabled = p > 0.5f && !searchHere) { select(SEARCH_TAB) }
                                .semantics { contentDescription = tabs[SEARCH_TAB].title; role = Role.Button },
                                contentAlignment = Alignment.Center) {
                                Icon(ImageVector.vectorResource(tabs[SEARCH_TAB].icon), null, tint = Color(0xFFBDBDBD), modifier = Modifier.size(24.dp))
                            }
                        }
                        if (hasTrack) {
                            val side = (BAR + BAR_GAP) * p
                            val r = androidx.compose.ui.unit.lerp(22.dp, BAR / 2, p)
                            card.compact = p > 0.5f; card.miniRadius = r
                            MiniPlayer(onOpen = { openPlayer() }, compact = p > 0.5f, radius = r,
                                modifier = Modifier.offset(x = side).width(full - side * 2).height(androidx.compose.ui.unit.lerp(MINI_HEIGHT, BAR, p)).glass(backdrop, r),
                                onBounds = { card.mini = it }, onCoverBounds = { card.miniCover = it }, hideContent = playerOpen || card.moving)
                        }
                    }
                }
            },
        ) { padding ->
            CompositionLocalProvider(LocalBarInset provides padding.calculateBottomPadding()) {
            NavHost(
                nav, startDestination = "home",
                modifier = Modifier.padding(top = padding.calculateTopPadding(), bottom = if (route == "login") padding.calculateBottomPadding() else 0.dp)
                    .backdropSource(backdrop).nestedScroll(scrollWatch),
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(280)) { it / 8 } },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(280)) { it / 8 } },
            ) {
                composable("wave") { io.github.mag1c3r.ymuc.client.ui.WaveScreen(nav) }
                composable("home") { HomeScreen(nav) }
                composable("search") { SearchScreen(nav) }
                composable("collection") { CollectionScreen(nav) }
                composable("chart") { io.github.mag1c3r.ymuc.client.ui.ChartScreen(nav) }
                composable("releases") { io.github.mag1c3r.ymuc.client.ui.ReleasesScreen(nav) }
                composable("new-releases") { io.github.mag1c3r.ymuc.client.ui.NewReleasesScreen(nav) }
                composable("popular-playlists") { io.github.mag1c3r.ymuc.client.ui.PopularPlaylistsScreen(nav) }
                composable("listening") { io.github.mag1c3r.ymuc.client.ui.ListeningScreen(nav) }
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
        if ((playerOpen || card.moving) && now.track != null) PlayerCard(card, now.track?.coverUri,
            mini = { MiniPlayer(onOpen = {}, compact = card.compact, radius = card.miniRadius, hideCover = card.hero, modifier = Modifier.fillMaxSize()) }) { onDrag ->
            FullPlayer(nav, onClose = { closePlayer() }, onDrag = onDrag, onDragStop = { v -> if (card.shouldClose(v)) closePlayer() else scope.launch { card.settle() } },
                hideCover = card.hero, onCoverFrame = { card.cover = it })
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
private fun GlassTabs(backdrop: Backdrop, selected: Int, onSelect: (Int) -> Unit, fold: Float, fullWidth: androidx.compose.ui.unit.Dp,
                      onUnfold: () -> Unit, modifier: Modifier = Modifier) {
    var last by remember { mutableIntStateOf(maxOf(selected, 0)) }
    if (selected >= 0) last = selected
    val current by androidx.compose.runtime.rememberUpdatedState(last)
    val select by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val pillAlpha by animateFloatAsState(if (selected >= 0) 1f else 0f, tween(200), label = "pill-alpha")
    val waveIcon = rememberWaveIcon()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lensX = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    val stretch = remember { Animatable(1f) }
    var pressed by remember { mutableStateOf(false) }
    // While a touch or its settling runs, nothing else moves the lens.
    var busy by remember { mutableStateOf(false) }
    var gen by remember { mutableIntStateOf(0) }
    var placed by remember { mutableStateOf(false) }
    val swell by animateFloatAsState(if (pressed) 1.04f else 1f, spring(dampingRatio = 0.72f, stiffness = 700f), label = "bar-swell")
    // Android 13+: the lens really bends the icons under it (magnified in the middle, pulled in at the rim, with a
    // touch of colour split there), as Liquid Glass does. Older versions just magnify them.
    val refract = remember { if (Build.VERSION.SDK_INT >= 33) android.graphics.RuntimeShader(TAB_LENS) else null }

    // Folding, the capsule narrows to a circle at the left: the tabs fade out of it and the current one's icon fades in.
    Box(modifier.width(androidx.compose.ui.unit.lerp(fullWidth, BAR, fold)).height(BAR).graphicsLayer { scaleX = swell; scaleY = swell }
        .glass(backdrop, BAR / 2).then(if (fold > 0f) Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(BAR / 2)) else Modifier)) {
    BoxWithConstraints(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(fullWidth).fillMaxHeight()
        .graphicsLayer { alpha = (1f - fold * 1.8f).coerceIn(0f, 1f) }.padding(5.dp)) {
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
                        lift.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 1200f))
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
                    // As in Apple Music: a quick hop to the tab, and the lens starts to sink back while still landing.
                    scope.launch {
                        if (tap) {
                            stretch.animateTo(1.14f, tween(100, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                            if (gen == g) stretch.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 815f))
                        } else stretch.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 815f))
                    }
                    scope.launch {
                        val fly = launch { lensX.animateTo(slot(i), spring(dampingRatio = 0.82f, stiffness = 685f)) }
                        delay(if (tap) 160 else 120)
                        if (gen != g) return@launch
                        lift.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 990f))
                        fly.join()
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
            Box(Modifier.fillMaxSize().graphicsLayer {
                val l = lift.value
                renderEffect = if (Build.VERSION.SDK_INT >= 33 && refract != null && l > 0f) {
                    val r = frame()
                    refract.setFloatUniform("center", r.center.x, r.center.y)
                    refract.setFloatUniform("halfSize", r.width / 2, r.height / 2)
                    refract.setFloatUniform("lift", l)
                    // As the glass: the shift grows slower than the distance to the rim, so the lens never creases.
                    val band = minOf(px(18f), r.height / 2)
                    refract.setFloatUniform("band", band)
                    refract.setFloatUniform("depth", minOf(px(9f), 0.38f * band))
                    refract.setFloatUniform("zoom", 1.22f)
                    android.graphics.RenderEffect.createRuntimeShaderEffect(refract, "content").asComposeRenderEffect()
                } else null
            }) {
                // Grey icons, with the lens cut out of them.
                TabIcons(
                    waveIcon,
                    { i -> if (i == selected) androidx.compose.ui.graphics.lerp(Color.Black, Color(0xFFBDBDBD), lift.value) else Color(0xFFBDBDBD) },
                    Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
                        drawContent()
                        if (lift.value > 0f) { val r = frame(); drawPath(lensPath(r), Color.Black, alpha = lift.value, blendMode = androidx.compose.ui.graphics.BlendMode.DstOut) }
                    },
                )
                // Under the lens the icons are yellow and magnified.
                TabIcons(
                    waveIcon,
                    { Accent },
                    Modifier.drawWithContent {
                        if (lift.value > 0f) clipPath(lensPath(frame())) { this@drawWithContent.drawContent() }
                    }.graphicsLayer {
                        alpha = lift.value; val z = if (refract == null) 1.2f else 1f; scaleX = z; scaleY = z
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (bw > 0f) frame().center.x / bw else 0.5f, 0.5f)
                    },
                    decorative = true,
                )
            }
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
        }
        // For TalkBack: each tab is a button of its own.
        if (fold < 0.5f) Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                Box(Modifier.weight(1f).fillMaxHeight().semantics {
                    contentDescription = tab.title; this.selected = i == selected; role = Role.Tab
                    onClick(tab.title) { select(i); true }
                })
            }
        }
    }
    if (fold > 0f) {
        TabIcon(current, Accent, waveIcon,
            Modifier.align(Alignment.Center).size(24.dp).graphicsLayer { alpha = ((fold - 0.3f) / 0.7f).coerceIn(0f, 1f) })
        // Folded, a tap unfolds the tabs.
        Box(Modifier.matchParentSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onUnfold)
            .semantics { contentDescription = "Вкладки"; role = Role.Button })
    }
    }
}

/** Where the player card is between the mini player (0) and the full screen (1), and the pull of a finger on it. */
private class PlayerCardState(initial: Float) {
    val progress = Animatable(initial)
    val drag = Animatable(0f)
    var mini = androidx.compose.ui.geometry.Rect.Zero
    var miniCover = androidx.compose.ui.geometry.Rect.Zero
    var compact = false
    var miniRadius = 22.dp
    /** The mini cover, only while it is inside the mini player: a stale one sent the flying cover off to the top. */
    val landing get() = miniCover.takeIf { !it.isEmpty && mini.inflate(24f).contains(it.center) }
    /** The big cover in the player's coordinates; null while the lyrics are open. */
    var cover by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var hero by mutableStateOf(false)
    var moving by mutableStateOf(false)
    var height = 0f
    private var gen = 0

    suspend fun open() {
        val g = ++gen; moving = true
        // Start moving only once the full player is laid out and drawn (it says where its cover is), so the
        // first composition, which can take a moment, never eats the start of the motion.
        var n = 0
        while (cover == null && n++ < 20) androidx.compose.runtime.withFrameNanos { }
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        if (g != gen) return
        hero = cover != null && landing != null
        // As on iPhone: a quick grow (about a third of a second) without a bounce.
        progress.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 305f))
        if (g == gen) { hero = false; moving = false }
    }

    suspend fun close() = kotlinx.coroutines.coroutineScope {
        val g = ++gen; moving = true
        hero = cover != null && landing != null
        launch { drag.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 340f)) }
        progress.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 340f))
        if (g == gen) { hero = false; moving = false; cover = null }
    }

    fun shouldClose(velocity: Float) = drag.value > height * 0.18f || velocity > 2400f
    suspend fun settle() = drag.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 400f))
}

/**
 * The full player as a card over everything: it grows out of the mini player into the whole screen and shrinks back
 * into it, the cover flying between the two places; pulled down, it follows the finger. The mini player and the tabs
 * stay underneath the whole time, so nothing pops in when it closes.
 */
@Composable
private fun PlayerCard(card: PlayerCardState, coverUri: String?, mini: @Composable () -> Unit,
                       content: @Composable (onDrag: (Float) -> Unit) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        val w = with(d) { maxWidth.toPx() }; val h = with(d) { maxHeight.toPx() }
        card.height = h
        fun frame(): androidx.compose.ui.geometry.Rect {
            val p = card.progress.value
            val start = if (card.mini.isEmpty) androidx.compose.ui.geometry.Rect(16f * d.density, h - 150f * d.density, w - 16f * d.density, h - 86f * d.density) else card.mini
            val end = androidx.compose.ui.geometry.Rect(0f, card.drag.value, w, h + card.drag.value)
            return androidx.compose.ui.geometry.lerp(start, end, p)
        }
        fun radius(): Float {
            val p = card.progress.value
            // From the mini player's own corner (a capsule when the bar is folded) to the screen's.
            return if (p >= 1f && card.drag.value == 0f) 0f else androidx.compose.ui.util.lerp(card.miniRadius.value, 28f, p) * d.density
        }
        // Dims what is behind as the card grows.
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Color.Black, alpha = 0.5f * card.progress.value * (1f - card.drag.value / h).coerceIn(0f, 1f))
        })
        // The card: dark glass at first, the player fading in over it, clipped to the card's rounded rectangle.
        Box(Modifier.fillMaxSize().drawWithContent {
            val r = frame(); val path = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(r, androidx.compose.ui.geometry.CornerRadius(radius())))
            }
            clipPath(path) {
                drawRect(Color(0xFF1C1C1E), alpha = (card.progress.value / 0.25f).coerceIn(0f, 1f))
                this@drawWithContent.drawContent()
            }
        }) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val r = frame()
                translationX = r.left; translationY = r.top
                alpha = ((card.progress.value - 0.12f) / 0.5f).coerceIn(0f, 1f)
            }) {
                content { dy -> scope.launch { card.drag.snapTo((card.drag.value + dy).coerceAtLeast(0f)) } }
            }
            // The mini row rides on the top of the card, as wide as it, and fades as the card grows; shrinking,
            // it comes back and lands exactly on the mini player, whose own row is hidden meanwhile.
            val miniShown by remember { androidx.compose.runtime.derivedStateOf { card.progress.value < 0.5f } }
            if (miniShown && !card.mini.isEmpty) Box(Modifier.layout { m, c ->
                    val r = frame()
                    val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(r.width.toInt().coerceAtLeast(1), card.mini.height.toInt().coerceAtLeast(1)))
                    layout(c.maxWidth, c.maxHeight) { pl.place(r.left.toInt(), r.top.toInt()) }
                }.graphicsLayer { alpha = (1f - card.progress.value / 0.35f).coerceIn(0f, 1f) }) { mini() }
        }
        // The cover flying between the mini player and the full player.
        // Composed as soon as the player is, so it is ready the moment it has to fly; visible only in flight.
        val target = card.cover
        if (target != null && !target.isEmpty) {
            val tw = with(d) { target.width.toDp() }; val th = with(d) { target.height.toDp() }
            Box(Modifier.size(tw, th).graphicsLayer {
                val r = frame(); val p = card.progress.value
                val to = target.translate(r.left, r.top)
                val from = card.landing
                alpha = if (card.hero && from != null) 1f else 0f
                val now = androidx.compose.ui.geometry.lerp(from ?: to, to, p)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                translationX = now.left; translationY = now.top
                scaleX = now.width / target.width; scaleY = now.height / target.height
                shape = androidx.compose.foundation.shape.RoundedCornerShape(androidx.compose.ui.util.lerp(14f, 16f, p) * d.density / scaleX)
                clip = true
            }) {
                io.github.mag1c3r.ymuc.client.ui.Cover(coverUri, tw, radius = 0.dp, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun TabIcons(waveIcon: WaveIcon, tint: (Int) -> Color, modifier: Modifier, decorative: Boolean = true) {
    Row(modifier.fillMaxSize().clearAndSetSemantics {}) {
        tabs.forEachIndexed { i, _ ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                TabIcon(i, tint(i), waveIcon, Modifier.size(24.dp))
            }
        }
    }
}

/** A tab's icon. The wave tab's bars are drawn, so they can dance while the wave plays. */
@Composable
private fun TabIcon(i: Int, tint: Color, waveIcon: WaveIcon, modifier: Modifier) {
    if (i == 0) androidx.compose.foundation.Canvas(modifier) { drawWaveIcon(tint, waveIcon) }
    else Icon(ImageVector.vectorResource(tabs[i].icon), null, tint = tint, modifier = modifier)
}

/** One clock for every copy of the wave tab icon (grey, under the lens, folded), so the copies move as one. */
private class WaveIcon(val time: androidx.compose.runtime.State<Float>, val motion: androidx.compose.runtime.State<Float>)

@Composable
private fun rememberWaveIcon(): WaveIcon {
    val player = App.instance.player
    val active by player.wave.active.collectAsState()
    val now by player.state.collectAsState()
    val playing = active && now.playing
    val time = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val motion = animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "wave-icon")
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) androidx.compose.runtime.withFrameNanos { n -> if (last != 0L) time.floatValue += (n - last) / 1e9f; last = n }
    }
    return remember { WaveIcon(time, motion) }
}

// Bar heights of ic_tab_wave in its 24-unit box: the icon at rest.
private val WAVE_REST = floatArrayOf(5f, 12f, 18.4f, 10.4f, 4f)

/** Draws ic_tab_wave; while the wave plays each bar rises and falls at its own pace, like the bars on the Wave tab. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWaveIcon(color: Color, icon: WaveIcon) {
    val u = size.minDimension / 24f
    val left = (size.width - 24f * u) / 2
    val t = icon.time.value; val m = icon.motion.value
    for (i in 0 until 5) {
        val live = 4f + 16f * kotlin.math.abs(kotlin.math.sin(t * (2.1f + i * 0.37f) + i * 1.3f))
        val h = (WAVE_REST[i] + (live - WAVE_REST[i]) * m) * u
        drawRoundRect(color, androidx.compose.ui.geometry.Offset(left + (1.8f + i * 4.4f) * u, center.y - h / 2),
            androidx.compose.ui.geometry.Size(2.8f * u, h), androidx.compose.ui.geometry.CornerRadius(1.4f * u))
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

// The tab lens (a capsule at center, halfSize). Inside it the icons are magnified; near its rim the sample point
// moves outwards, so the rim shows what lies just past it bent in, with red and blue moving a little more and less.
private const val TAB_LENS = """
uniform shader content;
uniform float2 center;
uniform float2 halfSize;
uniform float lift;
uniform float band;
uniform float depth;
uniform float zoom;

float sdf(float2 p) {
    float r = min(halfSize.x, halfSize.y);
    float2 q = abs(p - center) - (halfSize - r);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float d = sdf(coord);
    if (d > 0.0) return content.eval(coord);
    float2 base = center + (coord - center) / mix(1.0, zoom, lift);
    float t = clamp(1.0 + d / band, 0.0, 1.0);
    float k = t * t;
    float2 n = float2(sdf(coord + float2(1.0, 0.0)) - sdf(coord - float2(1.0, 0.0)), sdf(coord + float2(0.0, 1.0)) - sdf(coord - float2(0.0, 1.0)));
    n = n / max(length(n), 0.0001);
    float2 disp = n * k * depth * lift;
    half4 g = content.eval(base + disp);
    half4 r = content.eval(base + disp * 1.25);
    half4 b = content.eval(base + disp * 0.75);
    return half4(r.r, g.g, b.b, max(g.a, max(r.a, b.a)));
}
"""

private val androidx.navigation.NavDestination.hierarchy get() = generateSequence(this) { it.parent }
