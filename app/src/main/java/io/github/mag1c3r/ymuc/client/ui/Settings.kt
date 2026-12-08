package io.github.mag1c3r.ymuc.client.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import io.github.mag1c3r.ymuc.client.data.Quality
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.BuildConfig
import io.github.mag1c3r.ymuc.client.data.Auth
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(nav: NavController, onCheckUpdates: () -> Unit) {
    val app = App.instance
    val account by app.auth.account.collectAsState()
    val mod by app.restore.state.collectAsState()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var licenses by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf<String?>(null) }
    var transitionDialog by remember { mutableStateOf(false) }
    // Re-read «Работа в фоне» after the system dialog closes.
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Настройки", nav)
        Group("Аккаунт")
        if (account == null) Line("Не выполнен вход", "Треки Яндекса играют 30 секунд", "Войти") { nav.navigate("login") }
        else Line(account!!.name.ifEmpty { account!!.login }, if (account!!.hasPlus) "Плюс активен — треки целиком и скачивание" else "Без Плюса треки Яндекса играют 30 секунд", "Выйти") { app.signOut() }

        Group("Антицензура")
        Toggle("Антицензура", "Заблокированные треки играют, не серые, с полными названиями; вырезанные треки на своих местах", mod.enabled) {
            scope.launch { app.restore.setEnabled(it) }
        }
        Toggle("Внешние источники", "Брать аудио заблокированных треков из сторонних баз (FckCensorData, FkCensorData), а не только из «Нашей базы»", mod.externalAllowed, enabled = mod.enabled) {
            scope.launch { app.restore.setExternalAllowed(it) }
        }
        val failure by app.restore.failure.collectAsState()
        Line("База", if (!mod.loaded) "Загрузка…" else if (mod.error.isNotEmpty()) mod.error else "${tracksWord(mod.count)}", "Обновить") { app.restore.refresh(force = true) }
        failure?.let { f ->
            Text(
                "Не удалось включить без цензуры: ${f.title} (${f.reason}). Если трек всё же заиграл, это версия Яндекса. " +
                    "Проверьте интернет и «Работу в фоне» ниже, затем включите трек ещё раз.",
                color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        val power = context.getSystemService(PowerManager::class.java)
        val unrestricted = remember(resumes) { power?.isIgnoringBatteryOptimizations(context.packageName) == true }
        Line(
            "Работа в фоне",
            if (unrestricted) "Без ограничений: база успевает загрузить следующий трек"
            else "Система может урезать сеть в фоне, и трек из базы сыграет в версии Яндекса",
            if (unrestricted) null else "Разрешить",
        ) {
            val pkg = Uri.parse("package:${context.packageName}")
            runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)) }
                .recoverCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }

        Group("Качество звука")
        val streamQuality by app.quality.stream.collectAsState()
        val downloadQuality by app.quality.download.collectAsState()
        // Only the name here; the bitrates are shown inside, where the quality is chosen.
        Line("При прослушивании", streamQuality.title, "Изменить") { qualityDialog = "stream" }
        Line("При скачивании", downloadQuality.title, "Изменить") { qualityDialog = "download" }
        val eq by app.equalizer.state.collectAsState()
        Line("Эквалайзер", if (eq.enabled) "Включён · " + (io.github.mag1c3r.ymuc.client.data.EqualizerSettings.PRESETS.firstOrNull { it.id == eq.preset }?.title ?: "свой") else "Выключен",
            "Настроить") { nav.navigate("equalizer") }

        val transition by app.transitions.mode.collectAsState()
        Line("Переход между треками", transition.title, "Изменить") { transitionDialog = true }

        Group("Хранилище")
        key(tick) {
            Line("Кэш прослушанного", "${formatSize(app.cacheSize())} · до 1 ГБ, недавние треки играют без интернета", "Очистить") { app.clearCache(); tick++ }
            Line("Скачанные", "${tracksWord(app.downloads.tracks.value.size)} · ${formatSize(app.downloads.totalSize())} · только внутри приложения", "Открыть") { nav.navigate("downloads") }
        }

        Group("О приложении")
        Line("Создатель", "Mag1c3R", null) {}
        Line("Обратная связь", "Telegram @Mag1c3R", "Написать") {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Mag1c3R")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Line("Версия ${BuildConfig.VERSION_NAME}", "Обновления приходят из GitHub-релизов", "Проверить", onCheckUpdates)
        Line("Что нового", "Изменения по версиям", "Открыть") { nav.navigate("whatsnew") }
        Line("Лицензии открытого кода", "Уведомления сторонних компонентов", "Показать") { licenses = true }
        Text("Не связан с Яндексом.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
        Spacer(Modifier.height(LocalBarInset.current))
    }
    qualityDialog?.let { which ->
        val current = if (which == "stream") app.quality.stream.value else app.quality.download.value
        AlertDialog(
            onDismissRequest = { qualityDialog = null },
            confirmButton = { TextButton(onClick = { qualityDialog = null }) { Text("Готово", color = Accent) } },
            title = { Text(if (which == "stream") "Качество при прослушивании" else "Качество при скачивании") },
            text = {
                Column {
                    Quality.entries.forEach { q ->
                        val view = androidx.compose.ui.platform.LocalView.current
                        Row(Modifier.fillMaxWidth().clickable {
                            Haptics.select(view)
                            if (which == "stream") app.quality.setStream(q) else app.quality.setDownload(q)
                            qualityDialog = null
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = q == current, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(q.title, fontSize = 16.sp)
                                Text(q.subtitle, color = Muted, fontSize = 13.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(if (which == "stream") "Полные треки Яндекса — с Плюсом. Восстановленные треки играют в качестве из базы."
                        else "Новое качество применяется к следующим скачиваниям.", color = Muted, fontSize = 12.sp)
                }
            },
        )
    }
    if (transitionDialog) AlertDialog(
        onDismissRequest = { transitionDialog = false },
        confirmButton = { TextButton(onClick = { transitionDialog = false }) { Text("Готово", color = Accent) } },
        title = { Text("Переход между треками") },
        text = {
            Column {
                io.github.mag1c3r.ymuc.client.player.Transition.entries.forEach { t ->
                    val view = androidx.compose.ui.platform.LocalView.current
                    Row(Modifier.fillMaxWidth().clickable { Haptics.select(view); app.transitions.setMode(t); transitionDialog = false }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = t == app.transitions.mode.value, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(t.title, fontSize = 16.sp)
                            Text(t.subtitle, color = Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
    )
    if (licenses) AlertDialog(
        onDismissRequest = { licenses = false },
        confirmButton = { TextButton(onClick = { licenses = false }) { Text("Закрыть", color = Accent) } },
        title = { Text("Лицензии открытого кода") },
        text = {
            Text(
                "Восстановление треков основано на FckCensor — Copyright (c) Hazzz895, лицензия MIT.\n\n" +
                    "База антицензуры собрана на основе FckCensorData (Hazzz895) и FkCensorData (fcensor-data).\n\n" +
                    "AndroidX, Jetpack Compose, Media3 — Apache License 2.0. OkHttp, Coil — Apache License 2.0.\n\n" +
                    "Голос в треках для автомикса слышит YAMNet (Google) на LiteRT — Apache License 2.0.\n\n" +
                    "Тексты песен для треков из базы — LRCLIB (lrclib.net).",
                fontSize = 13.sp,
            )
        },
    )
}

@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun Group(title: String) {
    Spacer(Modifier.height(12.dp))
    Text(title, color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

@Composable
private fun Line(title: String, subtitle: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(subtitle, color = Muted, fontSize = 13.sp)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Accent) }
    }
    HorizontalDivider(color = Color(0xFF1E1E1E), modifier = Modifier.padding(start = 16.dp))
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = if (enabled) Color.White else Muted)
            Text(subtitle, color = Muted, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Accent))
    }
    HorizontalDivider(color = Color(0xFF1E1E1E), modifier = Modifier.padding(start = 16.dp))
}

/** Yandex ID sign-in on Yandex's own page; the app keeps only the token Yandex returns. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(nav: NavController) {
    val app = App.instance
    var loading by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    fun handle(url: String): Boolean {
        val token = Auth.tokenFrom(url) ?: return false
        if (!done) {
            done = true
            app.auth.saveToken(token)
            app.refreshAccount()
            nav.popBackStack()
        }
        return true
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Вход через Яндекс ID", nav)
        if (loading) LinearProgressIndicator(color = Accent, modifier = Modifier.fillMaxWidth())
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = handle(request.url.toString())
                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { loading = true; if (handle(url)) view.stopLoading() }
                    override fun onPageFinished(view: WebView, url: String) { loading = false }
                }
                loadUrl(Auth.LOGIN_URL)
            }
        })
    }
}
