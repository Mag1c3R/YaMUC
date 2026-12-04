package io.github.mag1c3r.ymuc.client.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.ContentMetadata
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Quality
import io.github.mag1c3r.ymuc.client.data.Downloads
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.Cipher
import kotlin.math.min

/**
 * ymuc://track/<id> → where the audio actually is, in this order:
 *  1. «Скачанные» (encrypted file inside the app);
 *  2. the playback cache, when the whole track is already there (works offline);
 *  3. Yandex's own stream for this account (cached while it plays);
 *  4. the mod's base, for tracks Yandex blocks or gives only as a preview.
 */
@OptIn(UnstableApi::class)
class TrackDataSource(private val app: App) : DataSource {
    private val listeners = ArrayList<TransferListener>()
    private var inner: DataSource? = null
    private var uri: Uri? = null

    class Factory(private val app: App) : DataSource.Factory {
        override fun createDataSource(): DataSource = TrackDataSource(app)
    }

    override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val id = dataSpec.uri.lastPathSegment?.takeIf { it.all(Char::isDigit) } ?: throw IOException("Неверный трек")
        val download = app.downloads.file(id)
        if (download.isFile) return delegate(EncryptedFileDataSource(app.downloads.key), dataSpec)

        // Each quality is cached apart, so switching to «Превосходное» really brings the better file.
        val quality = app.quality.stream.value
        val cacheKey = "y:$id:${quality.kbps}"
        val cache = app.mediaCache
        fun cached(key: String): Boolean {
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            return length > 0 && cache.isCached(key, 0, length)
        }
        fun fromCache(key: String) = delegate(app.cacheFactory.createDataSource(), dataSpec.buildUpon().setUri("https://cache.invalid/$id").setKey(key).build())
        if (cached(cacheKey)) return fromCache(cacheKey)

        val track = app.track(id)
        val inBase = app.restore.inBase(id)
        var error: Exception? = null
        if (track?.available != false) {
            try {
                val s = runBlocking { app.api.streamUrl(id, quality.kbps) }
                // A 30-second preview is no use when the base has the whole track.
                if (!s.preview || !inBase) {
                    return delegate(app.cacheFactory.createDataSource(),
                        dataSpec.buildUpon().setUri(s.url).setKey(if (s.preview) "p:$id" else cacheKey).build())
                }
            } catch (e: Exception) { error = e }
        }
        // Offline: any quality already in the cache is better than nothing.
        Quality.entries.reversed().map { "y:$id:${it.kbps}" }.firstOrNull(::cached)?.let { return fromCache(it) }
        if (inBase) {
            val f = runBlocking { app.restore.audioFile(id) } ?: throw IOException("База не отдала трек")
            return delegate(FileDataSource(), dataSpec.buildUpon().setUri(Uri.fromFile(f)).build())
        }
        throw IOException(error?.message ?: "Трек недоступен", error)
    }

    private fun delegate(source: DataSource, spec: DataSpec): Long {
        listeners.forEach(source::addTransferListener)
        inner = source
        return source.open(spec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    override fun getUri(): Uri? = uri
    override fun getResponseHeaders(): Map<String, List<String>> = inner?.responseHeaders ?: emptyMap()
    override fun close() { try { inner?.close() } finally { inner = null } }
}

/** Plays a «Скачанные» file: AES-CTR, decrypted on the fly from any position. */
@OptIn(UnstableApi::class)
class EncryptedFileDataSource(private val key: ByteArray) : BaseDataSource(false) {
    private var raf: RandomAccessFile? = null
    private var cipher: Cipher? = null
    private var remaining = 0L
    private var uri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val id = dataSpec.uri.lastPathSegment ?: throw IOException("Неверный трек")
        val file = App.instance.downloads.file(id)
        val (r, c) = Downloads.openDecrypting(file, key, dataSpec.position)
        raf = r; cipher = c
        val left = file.length() - Downloads.HEADER - dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(dataSpec.length, left) else left
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val n = raf!!.read(buffer, offset, min(length.toLong(), remaining).toInt())
        if (n <= 0) return C.RESULT_END_OF_INPUT
        val plain = cipher!!.update(buffer, offset, n)
        System.arraycopy(plain, 0, buffer, offset, plain.size)
        remaining -= plain.size
        bytesTransferred(plain.size)
        return plain.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try { raf?.close() } finally { raf = null; cipher = null; if (uri != null) transferEnded(); uri = null }
    }
}

