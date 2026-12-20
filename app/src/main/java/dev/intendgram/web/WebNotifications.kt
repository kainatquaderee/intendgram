package dev.intendgram.web

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.intendgram.MainActivity
import dev.intendgram.R
import java.util.concurrent.ConcurrentHashMap
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/**
 * Android notification bridge for the page's Web Notifications API. GeckoView
 * owns the permission prompt; this class turns each shown notification into a
 * system notification and reports clicks/dismissals back to the page.
 */
class WebNotifications(private val context: Context) : WebNotificationDelegate {

    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        ensureChannel(context)
    }

    override fun onShowNotification(notification: WebNotification) {
        main.post {
            if (!canNotify()) {
                runCatching { notification.dismiss() }
                return@post
            }
            val key = key(notification)
            shown[key] = notification
            val id = key.hashCode()
            val open = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN
                putExtra(EXTRA_KEY, key)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pending = PendingIntent.getActivity(
                context,
                id,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_notification)
                .setContentTitle(notification.title?.takeIf { it.isNotBlank() } ?: "Instagram")
                .setContentText(notification.text.orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text.orEmpty()))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            if (notification.silent) {
                builder.setSilent(true)
            } else {
                notification.vibrate?.takeIf { it.isNotEmpty() }?.let { pattern ->
                    builder.setVibrate(pattern.map { it.toLong() }.toLongArray())
                }
            }
            notification.actions?.forEachIndexed { index, a ->
                val actionIntent = Intent(context, MainActivity::class.java).apply {
                    action = ACTION_OPEN
                    putExtra(EXTRA_KEY, key)
                    putExtra(EXTRA_ACTION, a.name)
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val actionPending = PendingIntent.getActivity(
                    context,
                    id * 31 + index,
                    actionIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(
                    R.drawable.ic_stat_notification,
                    a.title ?: a.name,
                    actionPending,
                )
            }
            runCatching { manager.notify(key, id, builder.build()) }
            runCatching { notification.show() }
        }
    }

    override fun onCloseNotification(notification: WebNotification) {
        main.post {
            val key = key(notification)
            shown.remove(key)
            runCatching { manager.cancel(key, key.hashCode()) }
        }
    }

    private fun canNotify(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun key(n: WebNotification): String =
        listOf(n.origin, n.tag, n.title, n.text).joinToString("|")

    companion object {
        const val CHANNEL_ID = "web_notifications"
        const val ACTION_OPEN = "dev.intendgram.OPEN_NOTIFICATION"
        const val EXTRA_KEY = "web_notification_key"
        const val EXTRA_ACTION = "web_notification_action"

        private val shown = ConcurrentHashMap<String, WebNotification>()

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Notifications",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Instagram and other web notifications"
            }
            manager.createNotificationChannel(channel)
        }

        /** Called by MainActivity for notification taps. */
        fun handleIntent(intent: Intent?) {
            if (intent?.action != ACTION_OPEN) return
            val key = intent.getStringExtra(EXTRA_KEY) ?: return
            val action = intent.getStringExtra(EXTRA_ACTION)
            val n = shown.remove(key) ?: return
            Handler(Looper.getMainLooper()).post {
                runCatching { if (action != null) n.click(action) else n.click() }
            }
        }
    }
}
