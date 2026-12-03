package ir.royalland.console

import org.json.JSONArray
import org.json.JSONObject

/** Converts bridge handler results to JSON without producing invalid output (B-28). */
object JsonValues {
    fun toJson(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> JSONObject.quote(v)
        is Boolean, is Number -> v.toString()
        is JSONArray, is JSONObject -> v.toString()
        is Collection<*> -> JSONArray(v).toString()
        is Map<*, *> -> JSONObject(v.entries.associate { it.key.toString() to it.value }).toString()
        is ByteArray -> JSONObject.quote(android.util.Base64.encodeToString(v, android.util.Base64.NO_WRAP))
        is Unit -> "null"
        else -> JSONObject.quote(v.toString())
    }
}
