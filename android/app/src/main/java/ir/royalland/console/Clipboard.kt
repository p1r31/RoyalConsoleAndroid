package ir.royalland.console

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** Android clipboard backing the original `clipboard.writeText/readText` calls. */
object Clipboard {
    fun write(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("RoyalConsole", text))
    }

    fun read(context: Context): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val item = cm.primaryClip?.getItemAt(0) ?: return ""
        return item.coerceToText(context)?.toString() ?: ""
    }

    fun clear(context: Context) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.clearPrimaryClip()
    }
}
