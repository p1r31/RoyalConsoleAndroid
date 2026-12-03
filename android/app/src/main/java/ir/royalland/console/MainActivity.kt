package ir.royalland.console

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private var webBridge: WebBridge? = null
    private var splash: TextView? = null
    private var fatalShown = false
    private var rendererLoaded = false

    private val pickFilesLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        SafHelper.onFilesPicked(uris)
    }
    private val createDocLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        SafHelper.onCreateDocument(uri)
    }
    private val keyLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        SafHelper.onKeyPicked(uri)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(R.color.rc_background)
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.parseColor("#14161a")
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.parseColor("#14161a")
        }

        root = FrameLayout(this)
        web = WebView(this)
        root.addView(
            web,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        splash = TextView(this).apply {
            text = "RoyalConsole"
            setTextColor(Color.parseColor("#d6d6d6"))
            textSize = 20f
            gravity = Gravity.CENTER
        }
        root.addView(
            splash,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        setContentView(root)

        SafHelper.attach(this, pickFilesLauncher, createDocLauncher, keyLauncher)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // Terminal content must not appear in the recents snapshot (B-25).
            setRecentsScreenshotEnabled(false)
        }

        // B-01: the runtime must exist before anything touches NodeRuntime.bridge.
        NodeRuntime.ensureStarted(applicationContext)
        NodeRuntime.onFatal = { message -> runOnUiThread { showFatal(message) } }
        NodeRuntime.onBootFinished = { runOnUiThread { checkState() } }
        checkState()
        configureWebView()
        startForegroundService()
        requestNotificationPermission()
        waitForRenderer()
        installBackHandler()
    }

    private fun startForegroundService() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, NodeService::class.java))
        } catch (e: Exception) {
            // Android 12+ can refuse a background start; the app still works in
            // the foreground, so never crash-loop here (B-21).
            android.util.Log.w("RoyalConsole", "foreground service start refused", e)
        }
    }

    private fun waitForRenderer() {
        Thread({
            // Fail fast on a boot error instead of always waiting 30 s (B-08).
            val deadline = System.currentTimeMillis() + 30_000
            while (!NodeRuntime.bridge.isNodeConnected &&
                NodeRuntime.fatalError == null &&
                System.currentTimeMillis() < deadline
            ) {
                try { Thread.sleep(200) } catch (_: InterruptedException) { break }
            }
            val connected = NodeRuntime.bridge.isNodeConnected
            runOnUiThread {
                if (NodeRuntime.fatalError != null) return@runOnUiThread
                if (connected) loadRenderer()
                else showFatal("RoyalConsole could not start its Node runtime.")
            }
        }, "rc-wait-node").start()
    }

    private fun checkState() {
        NodeRuntime.fatalError?.let { showFatal(it) }
    }

    private fun showFatal(message: String) {
        if (fatalShown || isFinishing || isDestroyed) return
        fatalShown = true
        AlertDialog.Builder(this)
            .setTitle("RoyalConsole")
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("Restart") { _, _ -> NodeRuntime.restartProcess(this) }
            .setNegativeButton("Close") { _, _ -> finish() }
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val s: WebSettings = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        s.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        s.allowUniversalAccessFromFileURLs = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.textZoom = 100
        s.cacheMode = WebSettings.LOAD_DEFAULT
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val assetLoader = WebViewAssetLoader.Builder()
            .setDomain(APP_HOST)
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return if (request.url.host == APP_HOST) {
                    assetLoader.shouldInterceptRequest(request.url)
                } else {
                    WebResourceResponse(
                        "text/plain", "utf-8", 403, "Blocked",
                        emptyMap(), ByteArrayInputStream(ByteArray(0))
                    )
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "https" && u.host == APP_HOST) return false
                if (u.scheme in setOf("http", "https", "mailto")) SafHelper.openExternal(this@MainActivity, u.toString())
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (url.startsWith(APP_ORIGIN)) {
                    rendererLoaded = true
                    runOnUiThread { splash?.let { root.removeView(it); splash = null } }
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                android.util.Log.w(TAG, "load error ${request.url}: ${error.description}")
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                android.util.Log.e(TAG, "WebView renderer gone (crash=${detail.didCrash()})")
                runOnUiThread { rebuildWebView() }
                return true
            }
        }

        webBridge = WebBridge(this, NodeRuntime.bridge)
        web.addJavascriptInterface(webBridge!!, "RoyalAndroid")
        NodeRuntime.bridge.webView = web
        NodeRuntime.bridge.onNodeConnected = { runOnUiThread { if (!rendererLoaded && NodeRuntime.fatalError == null) loadRenderer() } }

        injectPreload()
    }

    private fun injectPreload() {
        val preload = assets.open("www/src/preload-android.js").bufferedReader().use { it.readText() }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, preload, setOf(APP_ORIGIN))
        } else {
            android.util.Log.w(TAG, "DOCUMENT_START_SCRIPT unsupported; falling back to onPageStarted")
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    if (request.url.host == APP_HOST) assetLoaderForFallback().shouldInterceptRequest(request.url)
                    else WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.scheme == "https" && u.host == APP_HOST) return false
                    if (u.scheme in setOf("http", "https", "mailto")) SafHelper.openExternal(this@MainActivity, u.toString())
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (url.startsWith(APP_ORIGIN)) view.evaluateJavascript(preload, null)
                }
            }
        }
    }

    private fun assetLoaderForFallback(): WebViewAssetLoader = WebViewAssetLoader.Builder()
        .setDomain(APP_HOST)
        .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
        .build()

    private fun rebuildWebView() {
        try {
            root.removeView(web)
            web.destroy()
        } catch (_: Exception) {}
        web = WebView(this)
        root.addView(web, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        configureWebView()
        if (NodeRuntime.bridge.isNodeConnected) loadRenderer()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun loadRenderer() {
        if (isFinishing || isDestroyed) return
        NodeRuntime.bridge.webView = web
        NodeRuntime.bridge.resetRenderer()
        web.loadUrl("$APP_ORIGIN/www/src/index.html")
        web.postDelayed({ runOnUiThread { splash?.let { root.removeView(it); splash = null } } }, 1500)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    private fun installBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fatalShown) return
                web.evaluateJavascript(
                    "(function(){try{return window.__rcBack?window.__rcBack():false}catch(e){return false}})()"
                ) { value ->
                    if (value != "true") moveTaskToBack(true)
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onDestroy() {
        SafHelper.detach()
        NodeRuntime.bridge.webView = null
        NodeRuntime.bridge.onNodeConnected = null
        try {
            web.removeJavascriptInterface("RoyalAndroid")
            root.removeView(web)
            web.destroy()
        } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RoyalConsole/WebView"
        private const val APP_HOST = "appassets.androidplatform.net"
        private const val APP_ORIGIN = "https://$APP_HOST"
    }
}
