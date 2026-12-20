package app.ocmobile

import app.ocmobile.api.SlimJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class SlimJsonTest {
    private fun slim(s: String, text: Int = 400_000, picture: Int = 3_000_000, budget: Long = 40_000_000) =
        SlimJson(StringReader(s), text, picture, budget).parse()

    @Test fun sameAsKotlinxForOrdinaryJson() {
        val s = """{"a":[1,-2.5,3e2,true,false,null,"x\"y\\z\né 😀"],"b":{},"c":[],"d":{"e":"ж"}}"""
        assertEquals(Json.parseToJsonElement(s), slim(s))
    }

    @Test fun longTextIsCut() {
        val out = slim("""{"output":"${"a".repeat(1000)}","k":1}""", text = 100) as JsonObject
        val o = out["output"]!!.jsonPrimitive.content
        assertEquals(101, o.length)
        assertTrue(o.endsWith("…"))
        assertEquals("1", out["k"]!!.jsonPrimitive.content)
    }

    @Test fun picturesKeptUntilTheBudget() {
        val pic = "data:image/png;base64," + "A".repeat(500)
        val out = slim("""[{"url":"$pic"},{"url":"$pic"},{"url":"data:${"B".repeat(2000)}"}]""", picture = 1000, budget = 600) as JsonArray
        assertEquals(pic, (out[0] as JsonObject)["url"]!!.jsonPrimitive.content)
        assertEquals("", (out[1] as JsonObject)["url"]!!.jsonPrimitive.content) // over the budget
        assertEquals("", (out[2] as JsonObject)["url"]!!.jsonPrimitive.content) // over the picture cap
    }

    @Test fun bigAnswerStaysSmall() {
        val sb = StringBuilder("[")
        repeat(200) { i -> if (i > 0) sb.append(','); sb.append("""{"id":"m$i","text":"${"x".repeat(50_000)}"}""") }
        sb.append(']')
        val out = slim(sb.toString(), text = 1000) as JsonArray
        assertEquals(200, out.size)
        assertEquals(1001, ((out[199] as JsonObject)["text"]!!.jsonPrimitive.content).length)
    }
}
