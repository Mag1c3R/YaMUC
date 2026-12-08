package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.player.QueueEntry

/** «Очередь»: what plays next. Drag ≡ to reorder, × to remove, tap to play from there. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun QueueSheet(onClose: () -> Unit) {
    val app = App.instance
    val queue by app.player.queue.collectAsState()
    val wave by app.player.wave.active.collectAsState()
    val now by app.player.state.collectAsState()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The order shown while dragging; the player gets the move when the finger lifts.
    var draggingKey by remember { mutableStateOf<Int?>(null) }
    var dragFrom by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val items = remember(queue) { queue.upNext.toMutableStateList() }
    val list = rememberLazyListState()
    val base = (queue.current?.index ?: -1) + 1

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Color(0xFF141414), contentColor = Color.White) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Очередь", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(when {
                        wave -> "Моя волна · треки подгружаются сами"
                        queue.shuffled -> "Перемешано · порядок меняется выключением перемешивания"
                        else -> "Далее ${tracksWord(items.size)} · перетащите ≡, чтобы поменять порядок"
                    }, color = Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(state = list, modifier = Modifier.weight(1f)) {
                queue.current?.let { c ->
                    item(key = "now") { Column {
                        Text("Сейчас играет", color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp))
                        QueueRow(c, current = true, playing = now.playing, draggable = false, onPlay = {}, onRemove = null, handle = Modifier)
                        Text("Далее", color = Muted, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
                    } }
                }
                items(items, key = { it.index }) { e ->
                    val dragging = draggingKey == e.index
                    val elevation by animateDpAsState(if (dragging) 16.dp else 0.dp, label = "q-elev")
                    val scale by animateFloatAsState(if (dragging) 1.03f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "q-scale")
                    val handle = if (queue.shuffled) Modifier else Modifier.pointerInput(e.index) {
                        detectDragGestures(
                            onDragStart = { draggingKey = e.index; dragFrom = items.indexOfFirst { it.index == e.index }; dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val info = list.layoutInfo.visibleItemsInfo
                                val me = info.firstOrNull { it.key == e.index } ?: return@detectDragGestures
                                val center = me.offset + dragOffset + me.size / 2f
                                val target = info.firstOrNull { it.key != e.index && it.key is Int && center.toInt() in it.offset..(it.offset + it.size) }
                                if (target != null) {
                                    val from = items.indexOfFirst { it.index == e.index }
                                    val to = items.indexOfFirst { it.index == target.key }
                                    if (from >= 0 && to >= 0) { items.add(to, items.removeAt(from)); dragOffset += me.offset - target.offset }
                                }
                            },
                            onDragEnd = {
                                val to = items.indexOfFirst { it.index == e.index }
                                if (dragFrom >= 0 && to >= 0 && to != dragFrom) app.player.move(base + dragFrom, base + to)
                                draggingKey = null; dragOffset = 0f
                            },
                            onDragCancel = { draggingKey = null; dragOffset = 0f },
                        )
                    }
                    Column(
                        Modifier.zIndex(if (dragging) 1f else 0f)
                            .then(if (dragging) Modifier else Modifier.animateItem())
                            .graphicsLayer { translationY = if (dragging) dragOffset else 0f; scaleX = scale; scaleY = scale }
                            .shadow(elevation, RoundedCornerShape(12.dp))
                            .background(if (dragging) Color(0xFF242424) else Color.Transparent),
                    ) {
                        QueueRow(e, current = false, playing = false, draggable = !queue.shuffled, onPlay = { app.player.playAt(e.index) },
                            onRemove = { items.removeAll { it.index == e.index }; app.player.remove(e.index) }, handle = handle)
                    }
                }
                if (items.isEmpty()) item {
                    Text(if (wave) "Следующие треки волны уже грузятся…" else "Дальше ничего нет. Добавьте треки через ⋮ → «Играть следующим».",
                        color = Muted, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                }
            }
        }
    }
}

@Composable
private fun QueueRow(e: QueueEntry, current: Boolean, playing: Boolean, draggable: Boolean, onPlay: () -> Unit, onRemove: (() -> Unit)?, handle: Modifier) {
    val t = e.track
    val view = androidx.compose.ui.platform.LocalView.current
    Row(Modifier.fillMaxWidth().clickable(enabled = !current) { Haptics.tap(view); onPlay() }.padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Cover(t.coverUri, 46.dp, radius = 8.dp)
            if (current) androidx.compose.foundation.layout.Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                EqualizerBars(playing, Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.fullTitle, color = if (current) Accent else Color.White, fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.inBase) { UncensoredMark(); Spacer(Modifier.width(5.dp)) }
                Text(t.artistLine, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Убрать из очереди", tint = Muted) }
        if (draggable) Icon(Icons.Filled.DragHandle, "Перетащить", tint = Color.White.copy(alpha = 0.7f), modifier = handle.size(44.dp).padding(10.dp))
    }
}
