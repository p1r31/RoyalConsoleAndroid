package ir.royalland.console

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class JsonValuesTest {
    @Test
    fun primitivesAndStrings() {
        assertEquals("null", JsonValues.toJson(null))
        assertEquals("null", JsonValues.toJson(JSONObject.NULL))
        assertEquals("true", JsonValues.toJson(true))
        assertEquals("42", JsonValues.toJson(42))
        assertEquals("\"hi\"", JsonValues.toJson("hi"))
        assertEquals("null", JsonValues.toJson(Unit))
    }

    @Test
    fun containers() {
        assertEquals("[1,2]", JsonValues.toJson(listOf(1, 2)))
        assertEquals("{\"a\":1}", JsonValues.toJson(mapOf("a" to 1)))
        assertEquals("[1]", JsonValues.toJson(JSONArray().put(1)))
        assertEquals("{\"a\":1}", JsonValues.toJson(JSONObject().put("a", 1)))
    }

    @Test
    fun stringsAreEscaped() {
        assertEquals("\"a\\\"b\"", JsonValues.toJson("a\"b"))
        assertEquals("\"a\\nb\"", JsonValues.toJson("a\nb"))
    }
}
