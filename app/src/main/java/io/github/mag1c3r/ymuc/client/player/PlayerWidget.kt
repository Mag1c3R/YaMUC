package io.github.mag1c3r.ymuc.client.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.MainActivity
import io.github.mag1c3r.ymuc.client.R
import io.github.mag1c3r.ymuc.client.data.coverUrl
import kotlinx.coroutines.launch

/**
 * Home screen widget in four sizes: a 2×2 square, a 4×1 strip, the 4×2 card and a large 4×3.
 * Each button sits in a full-height cell that takes the whole tap, not just the icon.
 * With nothing queued, play starts «Моя волна».
 */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = render(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val app = App.instance
        val player = app.player
        when (intent.action) {
            ACTION_TOGGLE -> if (player.state.value.track == null) player.playWave() else player.toggle()
            ACTION_NEXT -> player.next()
            ACTION_PREVIOUS -> player.previous()
            ACTION_LIKE -> player.state.value.track?.let { app.setLiked(it, it.id !in app.likes.value) }
        }
    }

    /** One of the layouts and what it shows. */
    private enum class Kind(val layout: Int, val sharpBackground: Boolean, val cover: Boolean, val details: Boolean) {
        SMALL(R.layout.widget_player_small, sharpBackground = true, cover = false, details = false),
        STRIP(R.layout.widget_player_strip, sharpBackground = false, cover = true, details = false),
        MEDIUM(R.layout.widget_player, sharpBackground = false, cover = true, details = true),
        LARGE(R.layout.widget_player_large, sharpBackground = false, cover = true, details = true),
    }

    companion object {
        private const val ACTION_TOGGLE = "io.github.mag1c3r.ymuc.client.widget.TOGGLE"
        private const val ACTION_NEXT = "io.github.mag1c3r.ymuc.client.widget.NEXT"
        private const val ACTION_PREVIOUS = "io.github.mag1c3r.ymuc.client.widget.PREVIOUS"
        private const val ACTION_LIKE = "io.github.mag1c3r.ymuc.client.widget.LIKE"

        private var coverFor: String? = null
        private var cover: Bitmap? = null      // rounded, for the cover slot
        private var sharp: Bitmap? = null      // square, fills the 2×2 widget
        private var blurred: Bitmap? = null    // soft and dark, behind the bigger layouts

        fun hasWidgets(context: Context) =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, PlayerWidget::class.java)).isNotEmpty()

        /** Redraws every placed widget from the player's state; loads the cover when the track changed. */
        fun render(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                val views = if (Build.VERSION.SDK_INT >= 31) {
                    // The launcher picks the layout that fits as the widget is resized.
                    RemoteViews(mapOf(
                        SizeF(100f, 100f) to build(context, Kind.SMALL),
                        SizeF(200f, 40f) to build(context, Kind.STRIP),
                        SizeF(200f, 115f) to build(context, Kind.MEDIUM),
                        SizeF(200f, 250f) to build(context, Kind.LARGE),
                    ))
                } else build(context, pick(manager.getAppWidgetOptions(id)))
                manager.updateAppWidget(id, views)
            }
            loadCover(context)
        }

        /** Before Android 12: choose by the size the launcher reports. */
        private fun pick(o: Bundle): Kind {
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
            return when {
                w < 200 -> Kind.SMALL
                h < 100 -> Kind.STRIP
                h < 250 -> Kind.MEDIUM
                else -> Kind.LARGE
            }
        }

        private fun build(context: Context, kind: Kind): RemoteViews {
            val app = App.instance
            val now = app.player.state.value
            val t = now.track
            val v = RemoteViews(context.packageName, kind.layout)
            v.setTextViewText(R.id.w_title, t?.fullTitle ?: "Моя волна")
            v.setTextViewText(R.id.w_artist, t?.artistLine ?: "Нажмите ▶ — поток под ваш вкус")
            v.setImageViewResource(R.id.w_play, if (now.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            val fresh = t != null && coverFor == t.coverUri
            val bg = if (kind.sharpBackground) sharp else blurred
            if (fresh && bg != null) v.setImageViewBitmap(R.id.w_bg, bg) else v.setImageViewResource(R.id.w_bg, android.R.color.transparent)
            if (kind.cover) {
                if (fresh && cover != null) v.setImageViewBitmap(R.id.w_cover, cover)
                else v.setImageViewResource(R.id.w_cover, R.drawable.widget_cover_placeholder)
            }
            if (kind.details) {
                v.setTextViewText(R.id.w_label, if (app.player.wave.active.value) "МОЯ ВОЛНА" else "YAMUC")
                val pos = app.player.position()
                val dur = app.player.duration()
                v.setChronometer(R.id.w_time, SystemClock.elapsedRealtime() - pos, null, now.playing)
                v.setTextViewText(R.id.w_total, if (dur > 0) time(dur) else "")
                v.setProgressBar(R.id.w_progress, 1000, if (dur > 0) (pos * 1000 / dur).toInt().coerceIn(0, 1000) else 0, false)
                val canLike = t != null && app.auth.account.value != null
                v.setViewVisibility(R.id.w_like_cell, if (canLike) View.VISIBLE else View.GONE)
                v.setImageViewResource(R.id.w_like, if (t != null && t.id in app.likes.value) R.drawable.ic_w_heart_on else R.drawable.ic_w_heart)
                v.setOnClickPendingIntent(R.id.w_like_cell, action(context, ACTION_LIKE, 4))
            }
            v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setOnClickPendingIntent(R.id.w_play_cell, action(context, ACTION_TOGGLE, 1))
            v.setOnClickPendingIntent(R.id.w_next_cell, action(context, ACTION_NEXT, 2))
            v.setOnClickPendingIntent(R.id.w_prev_cell, action(context, ACTION_PREVIOUS, 3))
            return v
        }

        private fun loadCover(context: Context) {
            val app = App.instance
            val uri = app.player.state.value.track?.coverUri ?: return
            if (uri == coverFor) return
            coverFor = uri; cover = null; sharp = null; blurred = null
            app.scope.launch {
                val url = coverUrl(uri, 400) ?: return@launch
                val r = context.imageLoader.execute(ImageRequest.Builder(context).data(url).size(400).allowHardware(false).build())
                val bmp = ((r as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return@launch
                if (coverFor != uri) return@launch
                // Kept small: every layout's bitmaps travel to the launcher in one parcel.
                sharp = Bitmap.createScaledBitmap(bmp, 300, 300, true).copy(Bitmap.Config.RGB_565, false)
                cover = rounded(Bitmap.createScaledBitmap(bmp, 200, 200, true), 22f)
                blurred = blur(bmp)
                render(context)
            }
        }

        private fun time(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

        private fun action(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(context, code,
            Intent(context, PlayerWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun rounded(src: Bitmap, radius: Float): Bitmap {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            Canvas(out).drawRoundRect(RectF(0f, 0f, src.width.toFloat(), src.height.toFloat()), radius, radius, paint)
            return out
        }

        /** The cover's colours, washed out and darkened, so text and buttons stay readable on top. */
        private fun blur(src: Bitmap): Bitmap {
            val tiny = Bitmap.createScaledBitmap(src, 10, 10, true)
            val out = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(tiny, 30, 30, true), 120, 120, true).copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(out)
            c.drawColor(0x66000000)
            c.drawRect(0f, 0f, 120f, 120f, Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, 120f, 0x00000000, 0x8C000000.toInt(), Shader.TileMode.CLAMP)
            })
            return out.copy(Bitmap.Config.RGB_565, false)
        }
    }
}
