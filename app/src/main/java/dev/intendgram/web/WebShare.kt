package dev.intendgram.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Android-side "what do I do with this thing on screen" actions: share the
 * current link, and pull an image or video out of Instagram's CDN to either
 * save it to the gallery or hand it to the share sheet. CDN URLs are signed
 * and public, so a plain download with a browser UA is enough.
 * Supports https://, data: and blob: (via base64) URLs.
 */
object WebShare {

    private const val UA =
        "Mozilla/5.0 (Android 14; Mobile; rv:153.0) Gecko/153.0 Firefox/153.0"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val mimeMap = MimeTypeMap.getSingleton()

    fun copyText(context: Context, text: String) {
        main.post {
            runCatching {
                val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Intendgram", text))
            }
        }
    }

    fun shareText(context: Context, text: String, title: String = "Share link") {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
        runCatching {
            context.startActivity(
                Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun saveImage(context: Context, url: String) {
        ioRun(context, "Could not save image", "Saved to Pictures/Intendgram") {
            val (data, ext, mime) = fetchWithMeta(url, video = false)
            if (data == null) return@ioRun false
            saveToGallery(context, data, ext, mime, video = false)
            true
        }
    }

    fun shareImage(context: Context, url: String) = shareMedia(context, url, video = false)

    fun saveVideo(context: Context, url: String) {
        ioRun(context, "Could not save video", "Saved to Movies/Intendgram") {
            val (data, ext, mime) = fetchWithMeta(url, video = true)
            if (data == null) return@ioRun false
            saveToGallery(context, data, ext, mime, video = true)
            true
        }
    }

    fun shareVideo(context: Context, url: String) = shareMedia(context, url, video = true)

    private fun shareMedia(context: Context, url: String, video: Boolean) {
        val fail = if (video) "Could not share video" else "Could not share image"
        ioRun(context, fail, null) {
            val (data, ext, mime) = fetchWithMeta(url, video)
            if (data == null) return@ioRun false
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "intendgram-${System.currentTimeMillis()}.$ext")
            file.writeBytes(data)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            main.post {
                context.startActivity(
                    Intent.createChooser(send, if (video) "Share video" else "Share image")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            true
        }
    }

    private fun ioRun(
        context: Context,
        failMessage: String,
        okMessage: String?,
        work: () -> Boolean,
    ) {
        io.execute {
            val ok = runCatching(work).getOrDefault(false)
            val msg = if (ok) okMessage else failMessage
            if (msg != null) {
                main.post {
                    Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Returns (dataBytes, extension, mimeType) or (null, "", "") on failure. */
    private fun fetchWithMeta(url: String, video: Boolean): Triple<ByteArray?, String, String> {
        return if (url.startsWith("data:", true)) {
            // data URI: extract base64
            val afterData = url.substringAfter("data:")
            val commaIdx = afterData.indexOf(',')
            if (commaIdx >= 0) {
                val meta = afterData.substring(0, commaIdx).lowercase()
                val b64 = afterData.substring(commaIdx + 1)
                val raw = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
                val mime = meta.substringBefore(';').takeIf { it.contains("/") } ?: ""
                val ext = mimeMap.getExtensionFromMimeType(mime)
                    ?.takeIf { it.isNotBlank() }
                    ?: guessExt(url, video)
                Triple(raw, ext, if (mime.isNotBlank()) mime else guessMime(ext, video))
            } else Triple(null, "", "")
        } else if (url.startsWith("blob:", true)) {
            // blob URLs can't be fetched from Android; page already converts blob→data
            Triple(null, "", "")
        } else {
            fetchHttp(url, video)
        }
    }

    /** Download with streaming, sniff content-type and extension from response. */
    private fun fetchHttp(url: String, video: Boolean): Triple<ByteArray?, String, String> = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", "https://www.instagram.com/")
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching Triple(null, "", "")
            val mime = conn.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "application/octet-stream" && it != "*/*" }
            // Stream to byte array (files are < 50MB for IG media)
            val data = conn.inputStream.use { it.readBytes() }
            // Guess extension from mime, fallback to URL path
            val ext = mime?.let { mimeMap.getExtensionFromMimeType(it) }
                ?.takeIf { it.isNotBlank() }
                ?: guessExt(url, video)
            Triple(data, ext, mime ?: guessMime(ext, video))
        } finally {
            conn.disconnect()
        }
    }.getOrNull() ?: Triple(null, "", "")

    private fun saveToGallery(
        context: Context,
        data: ByteArray,
        ext: String,
        mime: String,
        video: Boolean
    ) {
        val name = "intendgram-${System.currentTimeMillis()}.$ext"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (video) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    if (video) Environment.DIRECTORY_MOVIES + "/Intendgram"
                    else Environment.DIRECTORY_PICTURES + "/Intendgram",
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri: Uri = resolver.insert(collection, values)
                ?: error("no media store entry")
            resolver.openOutputStream(uri)?.use { it.write(data) } ?: error("no output stream")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(
                context.getExternalFilesDir(
                    if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
                ),
                "Intendgram",
            )
            dir.mkdirs()
            File(dir, name).writeBytes(data)
        }
    }

    private fun guessExt(url: String, video: Boolean): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val tail = path.substringAfterLast('/', path)
        val candidate = tail.substringAfterLast('.', "")
        return if (video) {
            if (candidate in setOf("mp4", "webm", "mov", "m4v", "mkv", "3gp")) candidate else "mp4"
        } else {
            when (candidate) {
                "png", "webp", "gif" -> candidate
                "jpeg" -> "jpg"
                else -> "jpg"
            }
        }
    }

    private fun guessMime(ext: String, video: Boolean): String = when (ext) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "3gp" -> "video/3gpp"
        else -> if (video) "video/mp4" else "image/jpeg"
    }
}
