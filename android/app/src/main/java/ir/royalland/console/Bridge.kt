package ir.royalland.console

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Loopback bridge between the WebView / Java side and the embedded Node runtime.
 *
 * Security: the listener is bound to 127.0.0.1 on a random port, but any app on
 * the device can scan localhost ports. Every connection therefore has to prove
 * the per-launch token (handed to Node through the environment only) before it
 * can send a single frame; unauthenticated sockets are closed after 3 s.
 *
 * Protocol (JSON lines): Java -> Node `invoke`/`send`/`req`, Node -> Java
 * `evt`/`res`/`req`. The first frame in each direction is the handshake
 * (`hello` with the token, answered by `ready`).
 */
class Bridge(val token: String) {
    companion object {
        private const val TAG = "RoyalConsole/Bridge"
        private const val HANDSHAKE_TIMEOUT_MS = 3000
        private const val MAX_LINE_CHARS = 1024 * 1024          // 1 MiB per frame
        private const val MAX_BATCH_BYTES = 256 * 1024          // terminal flush cap
    }

    private val tokenBytes = token.toByteArray(Charsets.UTF_8)
    private val server = ServerSocket()
    val port: Int
    private val lock = Any()
    private val writeLock = Any()

    @Volatile private var active: Socket? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile var webView: WebView? = null

    @Volatile var isNodeConnected = false
        private set
    private val connectedLatch = CountDownLatch(1)
    private val disconnectedLatch = CountDownLatch(1)

    /** Invoked on the main thread once the handshake succeeded. */
    @Volatile var onNodeConnected: (() -> Unit)? = null
    /** Invoked on the main thread when the authenticated socket drops. */
    @Volatile var onNodeDisconnected: (() -> Unit)? = null

    private val webCallbacks = ConcurrentHashMap<Int, (Boolean, String?) -> Unit>()
    private val pending = ConcurrentHashMap<Int, (Boolean, String?) -> Unit>()
    private val invokeChannels = ConcurrentHashMap<Int, String>()

    /** Number of open console/shell/panel sessions, used for the wake lock. */
    @Volatile var sessionCount = 0
        private set
    @Volatile var onSessionCountChanged: ((Int) -> Unit)? = null
    private val reqSeq = AtomicInteger()
    private val requestHandlers = ConcurrentHashMap<String, (JSONArray) -> Any?>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = java.util.concurrent.Executors.newCachedThreadPool { r ->
        Thread(r, "rc-bridge-req").apply { isDaemon = true }
    }

    init {
        server.reuseAddress = true
        server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
        port = server.localPort
        Thread({ acceptLoop() }, "rc-bridge-accept").apply { isDaemon = true }.start()
    }

    fun handler(name: String, fn: (JSONArray) -> Any?) { requestHandlers[name] = fn }

    private fun acceptLoop() {
        while (!server.isClosed) {
            val s = try { server.accept() } catch (e: Exception) { break }
            Thread({ serve(s) }, "rc-bridge-conn").apply { isDaemon = true }.start()
        }
    }

    private fun serve(s: Socket) {
        try {
            s.soTimeout = HANDSHAKE_TIMEOUT_MS
            s.tcpNoDelay = true
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val first = readBoundedLine(reader, 4096) ?: return closeQuietly(s)
            val hello = try { JSONObject(first) } catch (e: Exception) { return closeQuietly(s) }
            val given = hello.optString("token").toByteArray(Charsets.UTF_8)
            if (hello.optString("t") != "hello" || !MessageDigest.isEqual(given, tokenBytes)) {
                Log.w(TAG, "rejected unauthenticated bridge connection")
                return closeQuietly(s)
            }
            synchronized(lock) {
                val current = active
                if (current != null && !current.isClosed) {
                    Log.w(TAG, "rejected second bridge connection")
                    return closeQuietly(s)
                }
                active = s
                writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
            }
            s.soTimeout = 0
            writeRaw(JSONObject().put("t", "ready").toString() + "\n")
            isNodeConnected = true
            connectedLatch.countDown()
            mainHandler.post { onNodeConnected?.invoke() }
            readLoop(reader, s)
        } catch (e: Exception) {
            Log.d(TAG, "bridge connection ended: $e")
        } finally {
            synchronized(lock) {
                if (active === s) { active = null; writer = null }
            }
            val wasConnected = isNodeConnected
            isNodeConnected = false
            failAll("node disconnected")
            closeQuietly(s)
            if (wasConnected) {
                disconnectedLatch.countDown()
                mainHandler.post { onNodeDisconnected?.invoke() }
            }
        }
    }

    private fun readLoop(reader: BufferedReader, s: Socket) {
        try {
            while (true) {
                val line = readBoundedLine(reader, MAX_LINE_CHARS) ?: break
                if (line.isBlank()) continue
                val m = try { JSONObject(line) } catch (e: Exception) { continue }
                onMessage(m)
            }
        } catch (e: Exception) {
            Log.d(TAG, "bridge read loop ended: $e")
        } finally {
            closeQuietly(s)
        }
    }

    /** Reads one line, returns null on EOF, timeout or when the line exceeds [max]. */
    private fun readBoundedLine(reader: BufferedReader, max: Int): String? {
        val sb = StringBuilder()
        while (sb.length <= max) {
            val c = reader.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString()
            if (c != '\r'.code) sb.append(c.toChar())
        }
        Log.w(TAG, "bridge frame exceeded $max chars; closing")
        return null
    }

    private fun closeQuietly(s: Socket) {
        try { s.close() } catch (_: Exception) {}
    }

    private fun onMessage(m: JSONObject) {
        when (m.optString("t")) {
            "evt" -> sendToRenderer(m.optString("ch"), m.optJSONArray("args") ?: JSONArray())
            "res" -> {
                val id = m.optInt("id", 0)
                val ok = m.optBoolean("ok", false)
                val cb = webCallbacks.remove(id) ?: pending.remove(id) ?: return
                val channel = invokeChannels.remove(id)
                if (channel == "open" && ok) bumpSessions(1)
                if (ok) cb(true, valueToJson(m.opt("val")))
                else cb(false, m.optString("err", "bridge error"))
            }
            "req" -> dispatchRequest(m)
        }
    }

    private fun dispatchRequest(m: JSONObject) {
        val ch = m.optString("ch")
        val id = m.optInt("id", 0)
        val args = m.optJSONArray("args") ?: JSONArray()
        executor.execute {
            try {
                val handler = requestHandlers[ch] ?: throw IllegalStateException("No handler for '$ch'")
                val value = handler(args)
                write(JSONObject().put("t", "res").put("id", id).put("ok", true).put("val", value))
            } catch (e: Throwable) {
                write(JSONObject().put("t", "res").put("id", id).put("ok", false).put("err", e.message ?: e.toString()))
            }
        }
    }

    private fun valueToJson(v: Any?): String = JsonValues.toJson(v)

    private fun write(o: JSONObject) = writeRaw(o.toString() + "\n")

    private fun writeRaw(line: String) {
        val w = writer ?: return
        try {
            synchronized(writeLock) {
                w.write(line)
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "bridge write failed: $e")
        }
    }

    /** Renderer -> Node request (`ipcRenderer.invoke`). No fixed timeout: an SSH
     *  transfer may legitimately run for minutes; a dropped socket fails all
     *  pending calls immediately in [serve]'s finally block. */
    fun invoke(ch: String, argsJson: String, cbId: Int) {
        webCallbacks[cbId] = { ok, json -> resolveWeb(cbId, ok, json) }
        invokeChannels[cbId] = ch
        write(JSONObject().put("t", "invoke").put("id", cbId).put("ch", ch).put("args", JSONArray(argsJson)))
    }

    /** Renderer -> Node notification (`ipcRenderer.send`). */
    fun send(ch: String, argsJson: String) {
        if (ch == "close") bumpSessions(-1)
        write(JSONObject().put("t", "send").put("ch", ch).put("args", JSONArray(argsJson)))
    }

    @Synchronized
    private fun bumpSessions(delta: Int) {
        sessionCount = (sessionCount + delta).coerceAtLeast(0)
        val count = sessionCount
        mainHandler.post { onSessionCountChanged?.invoke(count) }
    }

    private fun resolveWeb(id: Int, ok: Boolean, json: String?) {
        val w = webView ?: return
        val payload = json?.let { JSONObject.quote(it) } ?: "null"
        val js = "window.__rcResolve($id, $ok, $payload);"
        mainHandler.post { w.evaluateJavascript(js, null) }
    }

    private val eventQueue = ArrayList<Pair<String, JSONArray>>()
    private val flushEvents: Runnable by lazy { Runnable { flushEventBatch() } }

    private fun flushEventBatch() {
        val batch: List<Pair<String, JSONArray>>
        synchronized(eventQueue) {
            batch = ArrayList(eventQueue)
            eventQueue.clear()
        }
        if (batch.isEmpty()) return
        val w = webView ?: return
        val arr = JSONArray()
        var bytes = 0
        var index = 0
        while (index < batch.size) {
            val item = JSONArray().put(batch[index].first).put(batch[index].second)
            val len = item.toString().length
            if (bytes + len > MAX_BATCH_BYTES && index > 0) break
            arr.put(item)
            bytes += len
            index++
        }
        // Very large floods continue on the next tick instead of building a
        // multi-megabyte JS string in one go.
        if (index < batch.size) {
            synchronized(eventQueue) {
                for (i in index until batch.size) eventQueue.add(batch[i])
            }
            mainHandler.postDelayed(flushEvents, 16)
        }
        w.evaluateJavascript("window.__rcEvtBatch($arr);", null)
    }

    private fun sendToRenderer(ch: String, args: JSONArray) {
        synchronized(eventQueue) { eventQueue.add(ch to args) }
        mainHandler.removeCallbacks(flushEvents)
        mainHandler.postDelayed(flushEvents, 16)
    }

    /** Java -> Node request, blocks the calling thread until Node answers. */
    fun requestSync(ch: String, args: JSONArray = JSONArray(), timeoutMs: Long = 20_000): String? {
        val id = -reqSeq.incrementAndGet()
        val latch = LinkedBlockingQueue<Any?>()
        pending[id] = { ok: Boolean, json: String? ->
            latch.offer(if (ok) json else RuntimeException(json ?: "bridge error"))
        }
        write(JSONObject().put("t", "req").put("id", id).put("ch", ch).put("args", args))
        val res = latch.poll(timeoutMs, TimeUnit.MILLISECONDS)
        if (res == null) {
            pending.remove(id)
            throw IllegalStateException("bridge request timed out: $ch")
        }
        if (res is Throwable) throw res
        return res as String?
    }

    /** Tells the shim that the renderer page was (re)loaded, so shells opened
     *  by the previous page are closed (B-09). */
    fun resetRenderer() {
        write(JSONObject().put("t", "rendererReset"))
    }

    /** Java -> Node request without waiting for a result. */
    fun notify(ch: String, args: JSONArray = JSONArray()) {
        val id = -reqSeq.incrementAndGet()
        write(JSONObject().put("t", "req").put("id", id).put("ch", ch).put("args", args))
    }

    fun failAll(reason: String) {
        for ((id, cb) in webCallbacks) {
            webCallbacks.remove(id)
            mainHandler.post { cb(false, reason) }
        }
        for ((id, cb) in pending) {
            pending.remove(id)
            cb(false, reason)
        }
    }

    /** Waits for the authenticated handshake. The latch stays open, so this can
     *  be called again after the activity is recreated (B-09). */
    fun awaitNode(timeoutMs: Long): Boolean =
        isNodeConnected || connectedLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

    fun awaitDisconnected(timeoutMs: Long): Boolean =
        !isNodeConnected || disconnectedLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
}
