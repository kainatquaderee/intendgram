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
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Android-side "what do I do with this thing on screen" actions: share the
 * current link, and pull an image or video out of Instagram's CDN to either
 * save it to the gallery or hand it to the share sheet. CDN URLs are signed
 * and public, so a plain download with a browser UA is enough.
 */
object WebShare {

    private const val UA =
        "Mozilla/5.0 (Android 14; Mobile; rv:153.0) Gecko/153.0 Firefox/153.0"
    private val main = Handler(Looper.getMainLooper())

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
        async(context, "Saved to Pictures/Intendgram", "Could not save image") {
            val data = fetch(url) ?: return@async false
            saveToGallery(context, url, data, video = false)
            true
        }
    }

    fun shareImage(context: Context, url: String) = shareMedia(context, url, video = false)

    fun saveVideo(context: Context, url: String) {
        async(context, "Saved to Movies/Intendgram", "Could not save video") {
            val data = fetch(url) ?: return@async false
            saveToGallery(context, url, data, video = true)
            true
        }
    }

    fun shareVideo(context: Context, url: String) = shareMedia(context, url, video = true)

    private fun shareMedia(context: Context, url: String, video: Boolean) {
        async(context, null, if (video) "Could not share video" else "Could not share image") {
            val data = fetch(url) ?: return@async false
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val ext = ext(url, video)
            val file = File(dir, "intendgram-${System.currentTimeMillis()}.$ext")
            file.writeBytes(data)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(mime(ext, video))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(
                Intent.createChooser(send, if (video) "Share video" else "Share image")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }
    }

    private fun async(context: Context, okMessage: String?, failMessage: String, work: () -> Boolean) {
        Thread {
            val ok = runCatching(work).getOrDefault(false)
            val msg = if (ok) okMessage else failMessage
            if (msg != null) {
                main.post {
                    Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun fetch(url: String): ByteArray? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", "https://www.instagram.com/")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun saveToGallery(context: Context, url: String, data: ByteArray, video: Boolean) {
        val ext = ext(url, video)
        val name = "intendgram-${System.currentTimeMillis()}.$ext"
        val mime = mime(ext, video)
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

    private fun ext(url: String, video: Boolean): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val tail = path.substringAfterLast('/', path)
        val candidate = tail.substringAfterLast('.', "")
        if (video) {
            return if (candidate in setOf("mp4", "webm", "mov", "m4v", "mkv", "3gp")) candidate else "mp4"
        }
        return when (candidate) {
            "png", "webp", "gif" -> candidate
            "jpeg" -> "jpg"
            else -> "jpg"
        }
    }

    private fun mime(ext: String, video: Boolean): String = when (ext) {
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
