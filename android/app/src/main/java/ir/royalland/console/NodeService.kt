package ir.royalland.console

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Log

/**
 * Keeps the process (and therefore every SSH connection and Node's event loop)
 * alive while the app is in the background, and shows the persistent
 * notification that replaces the Windows tray.
 *
 * `startForeground` is called FIRST: after `startForegroundService()` the app
 * has ~10 s to promote the service, and heavy work on the main thread can miss
 * that deadline (BUGS.md B-12). Node itself boots on its own thread.
 */
class NodeService : Service() {
    companion object { const val ACTION_QUIT = "ir.royalland.console.QUIT" }

    override fun onCreate() {
        super.onCreate()
        promoteToFront()
        NodeRuntime.ensureStarted(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_QUIT) {
            quit()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun promoteToFront() {
        try {
            val notification = Notifier.buildForeground(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(Notifier.NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // Android 12+ can refuse a start from the background; never crash-loop.
            Log.w("RoyalConsole/Service", "foreground service not allowed", e)
            stopSelf()
        }
    }

    /** User action: close every session (the process owns the sockets) and exit. */
    private fun quit() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Process.killProcess(Process.myPid())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
