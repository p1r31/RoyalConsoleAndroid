package ir.royalland.console

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two channels:
 *  - `royalconsole` (LOW): the ongoing foreground notification that replaces the
 *    Windows tray, with a Quit action;
 *  - `royalconsole_alerts` (DEFAULT): renderer events such as
 *    "<console> on <host> stopped", dismissible and one notification per event
 *    (BUGS.md B-10).
 */
object Notifier {
    const val CHANNEL_ID = "royalconsole"
    const val ALERT_CHANNEL_ID = "royalconsole_alerts"
    const val NOTIFICATION_ID = 1
    private val alertIds = AtomicInteger(1000)

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "RoyalConsole", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "RoyalConsole keeps SSH sessions and tmux consoles connected"
                    setShowBadge(false)
                }
            )
        }
        if (nm.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL_ID, "RoyalConsole alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Console stopped alerts"
                }
            )
        }
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildForeground(context: Context): android.app.Notification {
        ensureChannels(context)
        val quit = Intent(context, NodeService::class.java).setAction(NodeService.ACTION_QUIT)
        val quitIntent = PendingIntent.getService(
            context, 2, quit,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("RoyalConsole")
            .setContentText("RoyalConsole is running")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(contentIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Quit", quitIntent)
            .build()
    }

    fun buildAlert(context: Context, title: String, body: String): android.app.Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(contentIntent(context))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    fun show(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(context).notify(alertIds.incrementAndGet(), buildAlert(context, title, body))
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}
