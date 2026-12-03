package ir.royalland.console

import android.app.Activity
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject

/**
 * Object exposed to the renderer as `window.RoyalAndroid`. Only the transport
 * and the few Android-specific actions live here; all business logic stays in
 * the unmodified renderer and main process.
 *
 * Every method is defensive: an exception on the JavaBridge thread would kill
 * the process (BUGS.md B-19), so arguments are size-checked and failures are
 * reported back to the page instead of thrown.
 */
class WebBridge(private val activity: Activity, private val bridge: Bridge) {

    @JavascriptInterface
    fun invoke(ch: String, args: String, cbId: String) {
        try {
            if (args.length > MAX_ARGS) throw IllegalArgumentException("arguments too large")
            val id = cbId.toIntOrNull() ?: return
            bridge.invoke(ch, args, id)
        } catch (e: Throwable) {
            reject(cbId, e)
        }
    }

    @JavascriptInterface
    fun send(ch: String, args: String) {
        try {
            if (args.length > MAX_ARGS) return
            bridge.send(ch, args)
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "send failed", e)
        }
    }

    @JavascriptInterface
    fun pickKey(token: String) {
        try { SafHelper.pickKey(token) } catch (e: Throwable) { android.util.Log.w(TAG, "pickKey", e) }
    }

    @JavascriptInterface
    fun pickFiles(token: String) {
        try { SafHelper.pickFiles(token) } catch (e: Throwable) { android.util.Log.w(TAG, "pickFiles", e) }
    }

    @JavascriptInterface
    fun notify(title: String, body: String) {
        try { Notifier.show(activity, title, body) } catch (e: Throwable) { android.util.Log.w(TAG, "notify", e) }
    }

    @JavascriptInterface
    fun zoom(delta: Int) {
        activity.runOnUiThread {
            try {
                val w = bridge.webView ?: return@runOnUiThread
                when {
                    delta > 0 -> w.zoomIn()
                    delta < 0 -> w.zoomOut()
                    else -> w.setInitialScale(100)
                }
            } catch (e: Throwable) {
                android.util.Log.w(TAG, "zoom", e)
            }
        }
    }

    @JavascriptInterface
    fun toggleKeyboard() {
        activity.runOnUiThread {
            try {
                val w = bridge.webView ?: return@runOnUiThread
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                if (imm.isAcceptingText) {
                    imm.hideSoftInputFromWindow(w.windowToken, 0)
                } else {
                    w.evaluateJavascript(
                        "(function(){var t=document.querySelector('.term:not([hidden]) .xterm-helper-textarea');" +
                            "if(t){t.focus();return true}return false})()", null
                    )
                    w.postDelayed({ imm.showSoftInput(w, 0) }, 120)
                }
            } catch (e: Throwable) {
                android.util.Log.w(TAG, "toggleKeyboard", e)
            }
        }
    }

    @JavascriptInterface
    fun version(): String = BuildConfig.VERSION_NAME

    @JavascriptInterface
    fun toast(text: String) {
        activity.runOnUiThread { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show() }
    }

    private fun reject(cbId: String, e: Throwable) {
        android.util.Log.w(TAG, "bridge call failed", e)
        val id = cbId.toIntOrNull() ?: return
        bridge.webView?.post {
            bridge.webView?.evaluateJavascript(
                "window.__rcResolve($id, false, ${JSONObject.quote(e.message ?: "bridge error")});", null
            )
        }
    }

    companion object {
        private const val TAG = "RoyalConsole/WebBridge"
        private const val MAX_ARGS = 8 * 1024 * 1024
    }
}
