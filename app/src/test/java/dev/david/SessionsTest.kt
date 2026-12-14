package dev.david

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionsTest {
    @Test
    fun `plain string content`() {
        val message = JSONObject("""{"role":"user","content":"hello there"}""")
        assertEquals("hello there", Sessions.textOf(message))
    }

    @Test
    fun `block array content`() {
        val message =
            JSONObject("""{"role":"user","content":[{"type":"text","text":"hello"},{"type":"text","text":"you"}]}""")
        assertEquals("hello you", Sessions.textOf(message))
    }

    @Test
    fun `serialized block array inside a string`() {
        // This is what pi actually writes for a user message, and what made the drawer
        // show raw JSON as a title.
        val message =
            JSONObject("""{"role":"user","content":"[{\"type\":\"text\",\"text\":\"what is in movies\"}]"}""")
        assertEquals("what is in movies", Sessions.textOf(message))
    }

    @Test
    fun `non text blocks are ignored`() {
        val message =
            JSONObject("""{"role":"user","content":[{"type":"image","data":"..."},{"type":"text","text":"look"}]}""")
        assertEquals("look", Sessions.textOf(message))
    }

    @Test
    fun `unparseable content falls back to the raw string`() {
        val message = JSONObject("""{"role":"user","content":"[not json"}""")
        assertEquals("[not json", Sessions.textOf(message))
    }

    @Test
    fun `missing content is not a crash`() {
        assertEquals("", Sessions.textOf(JSONObject("""{"role":"user"}""")))
    }
}
