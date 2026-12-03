package ir.royalland.console

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Storage Access Framework glue. Android has no filesystem save dialog, so the
 * original `dialog.showSaveDialog` becomes ACTION_CREATE_DOCUMENT and the
 * original `fastGet` writes into an app-private proxy file that is then copied
 * into the chosen document.
 *
 * Cancellation uses CompletableFuture (null is a legal value); LinkedBlockingQueue
 * would throw NPE when the user cancels (BUGS.md B-17).
 */
object SafHelper {
    private const val TAG = "RoyalConsole/SAF"
    private const val MAX_KEY_BYTES = 64 * 1024

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activityRef: WeakReference<Activity>? = null
    private var pickLauncher: ActivityResultLauncher<Array<String>>? = null
    private var createLauncher: ActivityResultLauncher<String>? = null
    private var keyLauncher: ActivityResultLauncher<Array<String>>? = null

    private var pendingCreate: CompletableFuture<Uri?>? = null
    private var pendingPick: Pair<String, CompletableFuture<List<Uri>>>? = null
    private var pendingKey: Pair<String, CompletableFuture<Uri?>>? = null

    fun attach(
        activity: Activity,
        pick: ActivityResultLauncher<Array<String>>,
        create: ActivityResultLauncher<String>,
        key: ActivityResultLauncher<Array<String>>
    ) {
        synchronized(lock) {
            activityRef = WeakReference(activity)
            pickLauncher = pick
            createLauncher = create
            keyLauncher = key
        }
    }

    fun detach() {
        synchronized(lock) {
            activityRef = null
            pickLauncher = null
            createLauncher = null
            keyLauncher = null
            pendingCreate?.complete(null)
            pendingCreate = null
            pendingPick?.second?.complete(emptyList())
            pendingPick = null
            pendingKey?.second?.complete(null)
            pendingKey = null
        }
    }

    fun safeName(raw: String?, fallback: String = "file"): String = Names.safeName(raw, fallback)

    private fun runOnUi(block: () -> Unit) {
        val activity = activityRef?.get()
        if (activity != null && !activity.isFinishing) activity.runOnUiThread(block) else block()
    }

    fun createDocument(defaultPath: String?): JSONObject {
        val name = safeName(defaultPath?.substringAfterLast('/'), "download")
        val future = CompletableFuture<Uri?>()
        synchronized(lock) {
            if (pendingCreate != null) return JSONObject().put("canceled", true)
            pendingCreate = future
        }
        runOnUi {
            val launcher = synchronized(lock) { createLauncher }
            if (launcher != null) launcher.launch(name) else future.complete(null)
        }
        val uri = try {
            future.get(10, TimeUnit.MINUTES)
        } catch (e: Exception) {
            null
        } finally {
            synchronized(lock) { pendingCreate = null }
        }
        if (uri == null) return JSONObject().put("canceled", true)
        val proxy = Names.confinedFile(File(RoyalApp.instance.cacheDir, "saf"), "${UUID.randomUUID()}_$name")
        proxy.parentFile?.mkdirs()
        return JSONObject()
            .put("canceled", false)
            .put("filePath", proxy.absolutePath)
            .put("uri", uri.toString())
    }

    fun onCreateDocument(uri: Uri?) {
        synchronized(lock) { pendingCreate }?.complete(uri)
    }

    fun pickFiles(token: String) {
        val future = CompletableFuture<List<Uri>>()
        synchronized(lock) {
            if (pendingPick != null) { deliverFiles(token, emptyList()); return }
            pendingPick = token to future
        }
        runOnUi {
            val launcher = synchronized(lock) { pickLauncher }
            if (launcher != null) launcher.launch(arrayOf("*/*")) else future.complete(emptyList())
        }
        Thread({
            val uris = try { future.get(10, TimeUnit.MINUTES) } catch (e: Exception) { emptyList() }
            synchronized(lock) { pendingPick = null }
            deliverFiles(token, uris)
        }, "rc-saf-pick").start()
    }

    fun onFilesPicked(uris: List<Uri>) {
        synchronized(lock) { pendingPick }?.second?.complete(uris)
    }

    fun pickKey(token: String) {
        val future = CompletableFuture<Uri?>()
        synchronized(lock) {
            if (pendingKey != null) { deliverKey(token, ""); return }
            pendingKey = token to future
        }
        runOnUi {
            val launcher = synchronized(lock) { keyLauncher }
            if (launcher != null) launcher.launch(arrayOf("*/*")) else future.complete(null)
        }
        Thread({
            val uri = try { future.get(10, TimeUnit.MINUTES) } catch (e: Exception) { null }
            synchronized(lock) { pendingKey = null }
            deliverKey(token, uri?.let { copyKey(it) } ?: "")
        }, "rc-saf-key").start()
    }

    fun onKeyPicked(uri: Uri?) {
        synchronized(lock) { pendingKey }?.second?.complete(uri)
    }

    /** Imports a private key into the app-private .ssh directory with mode 0600. */
    private fun copyKey(uri: Uri): String? {
        val context = RoyalApp.instance
        val dir = File(context.filesDir, ".ssh").apply { mkdirs(); chmod(this, OsConstants.S_IRWXU) }
        val name = safeName(displayName(context, uri), "id_imported")
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var n = input.read(buffer)
            var total = 0
            while (n >= 0) {
                total += n
                if (total > MAX_KEY_BYTES) return null
                out.write(buffer, 0, n)
                n = input.read(buffer)
            }
            out.toByteArray()
        } ?: return null
        if (bytes.isEmpty()) return null
        val text = String(bytes, Charsets.US_ASCII)
        if (!text.contains("-----BEGIN ") && !text.startsWith("openssh-key-v1")) return null

        var target = Names.confinedFile(dir, name)
        var suffix = 1
        while (target.exists() && !target.readBytes().contentEquals(bytes)) {
            val stem = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            val candidate = if (ext == name) "$stem-$suffix" else "$stem-$suffix.$ext"
            target = Names.confinedFile(dir, candidate)
            suffix++
        }
        val tmp = Names.confinedFile(dir, "$name.tmp")
        try {
            tmp.writeBytes(bytes)
            chmod(tmp, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
            if (!tmp.renameTo(target)) throw IllegalStateException("rename failed")
            return target.absolutePath
        } catch (e: Exception) {
            tmp.delete()
            Log.w(TAG, "key import failed", e)
            return null
        } finally {
            // Never leave a world-readable copy behind.
            chmod(dir, OsConstants.S_IRWXU)
        }
    }

    private fun deliverKey(token: String, path: String) {
        val json = JSONObject.quote(path)
        NodeRuntime.bridge.webView?.post {
            NodeRuntime.bridge.webView?.evaluateJavascript("window.__rcKeyPicked(${JSONObject.quote(token)}, $json);", null)
        }
    }

    private fun deliverFiles(token: String, uris: List<Uri>) {
        val paths = ArrayList<String>()
        val context = RoyalApp.instance
        val dir = File(context.cacheDir, "uploads").apply { mkdirs() }
        uris.forEach { uri ->
            try {
                val name = safeName(displayName(context, uri), "upload-${UUID.randomUUID()}")
                val dst = Names.confinedFile(dir, "${UUID.randomUUID()}_$name")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dst.outputStream().use { input.copyTo(it) }
                }
                if (dst.length() > 0) paths.add(dst.absolutePath)
            } catch (e: Exception) {
                Log.w(TAG, "failed to copy picked file", e)
            }
        }
        val json = JSONArray(paths).toString()
        NodeRuntime.bridge.webView?.post {
            NodeRuntime.bridge.webView?.evaluateJavascript(
                "window.__rcFilesPicked(${JSONObject.quote(token)}, $json);", null
            )
        }
    }

    /** Copies a downloaded proxy file into the SAF document the user chose.
     *  Only files inside cacheDir/saf may be copied (B-27). */
    fun copyToUri(path: String, uriString: String) {
        val cacheRoot = File(RoyalApp.instance.cacheDir, "saf").canonicalFile
        val source = File(path).canonicalFile
        require(source.path.startsWith(cacheRoot.path + File.separator)) { "refusing to copy outside $cacheRoot" }
        val uri = Uri.parse(uriString)
        val input = source.inputStream()
        val output = RoyalApp.instance.contentResolver.openOutputStream(uri, "wt")
            ?: throw IllegalStateException("cannot open $uriString")
        input.use { output.use { input.copyTo(output) } }
        source.delete()
    }

    fun openExternal(context: Context, url: String) {
        val uri = try { Uri.parse(url) } catch (e: Exception) { return }
        if (!Names.isAllowedExternalUrl(url)) {
            Log.w(TAG, "blocked external scheme: ${uri.scheme}")
            return
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "openExternal failed", e)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return null
    }

    private fun chmod(f: File, mode: Int) {
        try { Os.chmod(f.absolutePath, mode) } catch (e: Exception) { Log.w(TAG, "chmod failed", e) }
    }
}
