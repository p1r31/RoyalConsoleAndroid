package ir.royalland.console

import android.content.Context
import android.content.Intent
import android.app.AlarmManager
import android.app.PendingIntent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the embedded Node.js runtime (nodejs-mobile v18.20.4) and the loopback
 * bridge. Node runs the original `src/main.js` through the `electron` shim.
 *
 * Lifecycle rules (BUGS.md B-01, B-09, B-12, B-13):
 *  - `bridge` is a lazy val, so touching it before start() is safe;
 *  - start is idempotent and all heavy work happens on a boot thread;
 *  - Node can only be started once per process, so an exit is fatal for this
 *    process: pending bridge calls fail and the UI offers a restart.
 */
object NodeRuntime {
    private const val TAG = "RoyalConsole/Node"
    private const val ASSET_DIR = "nodejs-project"

    /** Per-launch bridge token (hex, 32 bytes). Never logged, never in argv. */
    val token: String by lazy {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }
    val bridge: Bridge by lazy { Bridge(token) }

    private val started = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var fatalError: String? = null
        private set
    @Volatile private var bootEnded = false
    private val bootLatch = CountDownLatch(1)

    @Volatile var onFatal: ((String) -> Unit)? = null
    @Volatile var onBootFinished: (() -> Unit)? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun ensureStarted(context: Context) {
        if (started.compareAndSet(false, true)) {
            Thread({ boot(context.applicationContext) }, "rc-node-boot").apply { isDaemon = false }.start()
        }
    }

    private fun boot(context: Context) {
        try {
            val files = context.filesDir
            val userData = File(files, "royalconsole").apply { mkdirs() }
            File(files, ".ssh").apply { mkdirs(); chmod(this, OsConstants.S_IRWXU) }
            val cache = context.cacheDir.apply { mkdirs() }
            cleanStaleProxies(cache)
            bridge.onSessionCountChanged = { setSessionCount(it) }
            installRequestHandlers(context)
            copyAssets(context)

            if (Build.VERSION.SDK_INT >= 21) {
                val pageSize = try { Os.sysconf(OsConstants._SC_PAGESIZE) } catch (e: Exception) { 4096L }
                if (pageSize == 16384L) {
                    fail("This device uses 16 KB memory pages, which the bundled Node runtime does not support.")
                    return
                }
            }

            try {
                System.loadLibrary("node")
                System.loadLibrary("royalnode")
            } catch (e: UnsatisfiedLinkError) {
                fail("The embedded Node runtime could not be loaded on this device.")
                return
            }

            val port = bridge.port
            val code = startNodeWithArguments(
                arrayOf("node", File(files, "$ASSET_DIR/main.js").absolutePath),
                files.absolutePath, true, port, token,
                userData.absolutePath, cache.absolutePath, files.absolutePath
            )
            Log.i(TAG, "node exited with code $code")
            fail("RoyalConsole stopped unexpectedly.")
        } catch (e: Throwable) {
            Log.e(TAG, "node runtime failed", e)
            fail("RoyalConsole failed to start: ${e.message}")
        } finally {
            bootEnded = true
            bootLatch.countDown()
        }
    }

    private fun fail(message: String) {
        fatalError = message
        bridge.failAll("node runtime stopped")
        mainHandler.post { onFatal?.invoke(message) }
    }

    /** Waits for the boot attempt (success or failure) without consuming any state. */
    fun awaitBoot(timeoutMs: Long): Boolean = bootLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

    private fun installRequestHandlers(context: Context) {
        bridge.handler("saveDialog") { args ->
            val opts = args.optJSONObject(0)
            SafHelper.createDocument(opts?.optString("defaultPath"))
        }
        bridge.handler("safCopy") { args ->
            val o = args.optJSONObject(0) ?: JSONObject()
            SafHelper.copyToUri(o.optString("path"), o.optString("uri"))
            true
        }
        bridge.handler("clipboardWrite") { args -> Clipboard.write(context, args.optString(0)); true }
        bridge.handler("clipboardRead") { _ -> Clipboard.read(context) }
        bridge.handler("clipboardClear") { _ -> Clipboard.clear(context); true }
        bridge.handler("openExternal") { args ->
            SafHelper.openExternal(context, args.optString(0)); true
        }
        // `eval` is only reachable by the authenticated Node runtime, but it is
        // still limited to debug builds (B-27).
        bridge.handler("eval") { args ->
            if (!BuildConfig.DEBUG) throw IllegalStateException("eval is disabled in release builds")
            val w = bridge.webView
            val code = args.optString(0)
            if (w != null) {
                val done = LinkedBlockingQueue<String?>()
                w.post { w.evaluateJavascript(code) { v -> done.offer(v) } }
                done.poll(10, TimeUnit.SECONDS)
            } else null
        }
    }

    /** Copies the runtime assets to a temp dir and renames them into place, so a
     *  kill in the middle cannot leave a half-copied tree behind (B-12/B-30). */
    private fun copyAssets(context: Context) {
        val marker = File(context.filesDir, ".$ASSET_DIR.version")
        val version = BuildConfig.VERSION_CODE.toString()
        if (marker.exists() && marker.readText() == version) return
        val dst = File(context.filesDir, ASSET_DIR)
        val tmp = File(context.filesDir, "$ASSET_DIR.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        copyDir(context.assets, ASSET_DIR, tmp)
        if (dst.exists()) dst.deleteRecursively()
        if (!tmp.renameTo(dst)) throw IllegalStateException("could not move $ASSET_DIR into place")
        marker.writeText(version)
        Log.i(TAG, "copied $ASSET_DIR to ${dst.absolutePath}")
    }

    private fun copyDir(am: android.content.res.AssetManager, src: String, dst: File) {
        val children = am.list(src) ?: return
        if (children.isEmpty()) {
            dst.parentFile?.mkdirs()
            am.open(src).use { input -> dst.outputStream().use { input.copyTo(it) } }
            return
        }
        dst.mkdirs()
        for (c in children) copyDir(am, "$src/$c", File(dst, c))
    }

    private fun cleanStaleProxies(cache: File) {
        val cutoff = System.currentTimeMillis() - 60L * 60 * 1000
        listOf("saf", "uploads").forEach { name ->
            val dir = File(cache, name)
            dir.listFiles()?.forEach { f -> if (f.lastModified() < cutoff) f.delete() }
        }
    }

    /** Restart the whole process: Node cannot be restarted in-process (B-13). */
    fun restartProcess(context: Context) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pi = PendingIntent.getActivity(
            context, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.set(AlarmManager.RTC, System.currentTimeMillis() + 600, pi)
        Process.killProcess(Process.myPid())
    }

    /** Partial wake lock + Wi-Fi lock while at least one SSH session is open
     *  (B-22). Released as soon as the last session closes. */
    fun setSessionCount(count: Int) {
        mainHandler.post {
            try {
                if (count > 0) {
                    if (wakeLock == null) {
                        val pm = context().getSystemService(Context.POWER_SERVICE) as PowerManager
                        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "royalconsole:sessions").apply {
                            setReferenceCounted(false)
                            acquire()
                        }
                        val wm = context().applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                        @Suppress("DEPRECATION")
                        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                        wifiLock = wm.createWifiLock(mode, "royalconsole:sessions").apply {
                            setReferenceCounted(false)
                            acquire()
                        }
                        Log.i(TAG, "wake/wifi locks acquired")
                    }
                } else {
                    wakeLock?.let { if (it.isHeld) it.release() }
                    wifiLock?.let { if (it.isHeld) it.release() }
                    wakeLock = null
                    wifiLock = null
                    Log.i(TAG, "wake/wifi locks released")
                }
            } catch (e: Throwable) {
                Log.w(TAG, "wake lock error", e)
            }
        }
    }

    private fun context(): Context = RoyalApp.instance

    private fun chmod(dir: File, mode: Int) {
        try { Os.chmod(dir.absolutePath, mode) } catch (e: Exception) { Log.w(TAG, "chmod failed", e) }
    }

    /**
     * Starts Node in the calling thread and blocks until the runtime exits.
     * Implemented in src/main/cpp/native-lib.cpp.
     */
    external fun startNodeWithArguments(
        args: Array<String>,
        nodePath: String,
        redirectOutputToLogcat: Boolean,
        bridgePort: Int,
        bridgeToken: String,
        userDataDir: String,
        cacheDir: String,
        homeDir: String
    ): Int
}
