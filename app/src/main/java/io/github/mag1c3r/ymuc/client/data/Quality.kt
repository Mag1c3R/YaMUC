package io.github.mag1c3r.ymuc.client.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Audio quality, like in Yandex Music: the best variant Yandex has at or below [kbps]. */
enum class Quality(val kbps: Int, val title: String, val subtitle: String) {
    LOW(128, "Экономичное", "128 кбит/с и ниже — бережёт трафик"),
    NORMAL(192, "Оптимальное", "192 кбит/с — баланс звука и трафика"),
    HIGH(320, "Превосходное", "До 320 кбит/с — лучший звук"),
}

class QualitySettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun read(key: String) = runCatching { Quality.valueOf(prefs.getString(key, null) ?: "HIGH") }.getOrDefault(Quality.HIGH)

    private val _stream = MutableStateFlow(read("streamQuality"))
    private val _download = MutableStateFlow(read("downloadQuality"))
    /** Quality for listening online. */
    val stream: StateFlow<Quality> = _stream
    /** Quality for «Скачанные». */
    val download: StateFlow<Quality> = _download

    fun setStream(q: Quality) { _stream.value = q; prefs.edit().putString("streamQuality", q.name).apply() }
    fun setDownload(q: Quality) { _download.value = q; prefs.edit().putString("downloadQuality", q.name).apply() }
}
