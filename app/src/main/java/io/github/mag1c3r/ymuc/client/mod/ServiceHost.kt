package io.github.mag1c3r.ymuc.client.mod

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs the shared mod's catalogue service (assets/service, built from Yandex-Music-UnCensored-Core)
 * in a hidden WebView on https://appassets.androidplatform.net — the same service as the
 * desktop app and the Android web app. Requests: catalog, search, audio, status, refresh, toggle.
 */
class ServiceHost(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val dir = File(context.filesDir, "ymuc").apply { mkdirs() }
    private val pending = HashMap<Long, (String?, String?) -> Unit>()
    private val queue = ArrayList<() -> Unit>()
    private var seq = 0L
    private var ready = false
    var onChanged: ((String) -> Unit)? = null
    private val view: WebView

    init {
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
        view = createView(context, loader)
        view.loadUrl("$ORIGIN/assets/service/index.html")
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createView(context: Context, loader: WebViewAssetLoader) = WebView(context.applicationContext).apply {
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        addJavascriptInterface(Bridge(), "YMUCHost")
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
        }
    }

    /** op is message | get | set. */
    fun call(op: String, arg: JSONObject, reply: (String?, String?) -> Unit) {
        main.post {
            if (!ready) { queue += { call(op, arg, reply) }; return@post }
            val id = ++seq
            pending[id] = reply
            view.evaluateJavascript("ymucHandle($id,${JSONObject.quote(op)},${JSONObject.quote(arg.toString())})", null)
        }
    }

    suspend fun request(op: String, arg: JSONObject): JSONObject? = suspendCancellableCoroutine { c ->
        call(op, arg) { value, error ->
            if (!c.isActive) return@call
            if (error != null) c.resumeWithException(IllegalStateException(error))
            else c.resume(value?.takeIf { it.startsWith("{") }?.let { JSONObject(it) })
        }
    }

    suspend fun message(msg: JSONObject): JSONObject? = request("message", msg)

    private fun safe(name: String?): File? = name?.takeIf { Regex("[A-Za-z0-9._-]{1,80}").matches(it) }?.let { File(dir, it) }

    /** Only our own service page (an app asset) reaches this object. */
    private inner class Bridge {
        @JavascriptInterface fun ready() = main.post { ready = true; val q = queue.toList(); queue.clear(); q.forEach { it() } }.let { }
        @JavascriptInterface fun reply(id: Long, value: String?, error: String?) =
            main.post { pending.remove(id)?.invoke(value, error?.ifEmpty { null }) }.let { }
        @JavascriptInterface fun changed(json: String) = main.post { onChanged?.invoke(json) }.let { }
        @JavascriptInterface fun readFile(name: String?): String? = safe(name)?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        @JavascriptInterface fun writeFile(name: String?, data: String): Boolean =
            safe(name)?.let { runCatching { it.writeText(data); true }.getOrElse { e -> Log.w(TAG, "write $name", e); false } } ?: false
        @JavascriptInterface fun renameFile(from: String?, to: String?): Boolean {
            val a = safe(from); val b = safe(to)
            return a != null && b != null && a.renameTo(b)
        }
        @JavascriptInterface fun deleteFile(name: String?): Boolean = safe(name)?.delete() ?: false
    }

    companion object {
        private const val TAG = "YMUC"
        private const val ORIGIN = "https://appassets.androidplatform.net"
    }
}
