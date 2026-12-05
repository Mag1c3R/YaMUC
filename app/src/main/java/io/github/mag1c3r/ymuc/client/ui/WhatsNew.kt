package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import io.github.mag1c3r.ymuc.client.BuildConfig

/** One version from CHANGELOG.md: its intro text and its list of changes. */
private data class Release(val version: String, val intro: List<String>, val items: List<String>)

private fun parseChangelog(text: String): List<Release> {
    val out = ArrayList<Release>()
    var version: String? = null
    val intro = ArrayList<String>(); val items = ArrayList<String>()
    fun flush() { version?.let { out += Release(it, intro.toList(), items.toList()) }; intro.clear(); items.clear() }
    for (raw in text.lines()) {
        val line = raw.trim()
        when {
            line.startsWith("## ") -> { flush(); version = line.removePrefix("## ").trim() }
            version == null || line.isEmpty() -> {}
            line.startsWith("- ") -> items += line.removePrefix("- ")
            else -> intro += line
        }
    }
    flush()
    return out
}

/** Compares dotted versions: 0.1.10 is newer than 0.1.9. */
private fun compareVersions(a: String, b: String): Int {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }
    return 0
}

/** Settings → «Что нового»: every version's changes, the installed one opened and marked. */
@Composable
fun WhatsNewScreen(nav: NavController) {
    val context = LocalContext.current
    val releases = remember {
        runCatching { context.assets.open("CHANGELOG.md").bufferedReader().readText() }.map(::parseChangelog).getOrDefault(emptyList())
    }
    val current = BuildConfig.VERSION_NAME
    val start = remember { android.os.SystemClock.uptimeMillis() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Что нового", nav)
        if (releases.isEmpty()) {
            Text("Список изменений не найден", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(20.dp))
            return@Column
        }
        CompositionLocalProvider(LocalAppearStart provides start) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + LocalBarInset.current),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(releases, key = { _, r -> r.version }) { i, r ->
                    val cmp = compareVersions(r.version, current)
                    ReleaseCard(r, installed = cmp == 0, upcoming = cmp > 0, startOpen = cmp >= 0 || i == 0, modifier = Modifier.appear(i))
                }
            }
        }
    }
}

@Composable
private fun ReleaseCard(r: Release, installed: Boolean, upcoming: Boolean, startOpen: Boolean, modifier: Modifier) {
    var open by rememberSaveable(r.version) { mutableStateOf(startOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "chevron")
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth().pressScale(interaction, 0.98f).clip(shape)
        .background(if (installed) Accent.copy(alpha = 0.08f) else Color(0xFF1A1A1A))
        .then(if (installed) Modifier.border(1.dp, Accent.copy(alpha = 0.45f), shape) else Modifier)
        .clickable(interaction, ripple()) { open = !open }
        .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
        .padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Версия ${r.version}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            when {
                installed -> Badge("У вас", Accent, Color.Black)
                upcoming -> Badge("Скоро", Color.White.copy(alpha = 0.14f), Color.White)
            }
            Spacer(Modifier.weight(1f))
            Text("${r.items.size}", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
            Icon(Icons.Filled.ExpandMore, if (open) "Свернуть" else "Развернуть", tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 10.dp)) {
                r.intro.forEach { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp)) }
                r.items.forEach { item ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(Accent))
                        Spacer(Modifier.width(10.dp))
                        Text(item, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color) {
    Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp))
}
