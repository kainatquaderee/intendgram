package dev.intendgram.web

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
 * current link, and pull an image out of Instagram's CDN to either save it to
 * the gallery or hand it to the share sheet. CDN URLs are signed and public,
 * so a plain download with a browser UA is enough.
 */
object WebShare {

    private const val UA =
        "Mozilla/5.0 (Android 14; Mobile; rv:153.0) Gecko/153.0 Firefox/153.0"
    private val main = Handler(Looper.getMainLooper())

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
            saveToGallery(context, url, data)
            true
        }
    }

    fun shareImage(context: Context, url: String) {
        async(context, null, "Could not share image") {
            val data = fetch(url) ?: return@async false
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val ext = ext(url)
            val file = File(dir, "intendgram-${System.currentTimeMillis()}.$ext")
            file.writeBytes(data)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(if (ext == "png") "image/png" else "image/jpeg")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(
                Intent.createChooser(send, "Share image").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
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
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun saveToGallery(context: Context, url: String, data: ByteArray) {
        val name = "intendgram-${System.currentTimeMillis()}.${ext(url)}"
        val mime = if (ext(url) == "png") "image/png" else "image/jpeg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Intendgram")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("no media store entry")
            resolver.openOutputStream(uri)?.use { it.write(data) } ?: error("no output stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Intendgram")
            dir.mkdirs()
            File(dir, name).writeBytes(data)
        }
    }

    private fun ext(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".png") -> "png"
            path.endsWith(".webp") -> "webp"
            else -> "jpg"
        }
    }
}