package dev.david

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test
    fun `text delta becomes a delta`() {
        val e =
            Protocol.decode(
                """{"type":"message_update","assistantMessageEvent":{"type":"text_delta","contentIndex":1,"delta":" ready"}}""",
            )
        assertEquals(Event.Delta(" ready"), e)
    }

    @Test
    fun `thinking delta is dropped`() {
        val e =
            Protocol.decode(
                """{"type":"message_update","assistantMessageEvent":{"type":"thinking_delta","contentIndex":0,"delta":"The user"}}""",
            )
        assertNull(e)
    }

    @Test
    fun `a tool call becomes a short status line`() {
        assertEquals(
            Event.Working("running a command"),
            Protocol.decode("""{"type":"tool_execution_start","toolName":"bash"}"""),
        )
        assertEquals(
            Event.Working("looking in Download"),
            Protocol.decode(
                """{"type":"tool_execution_start","toolName":"grep","args":{"path":"/storage/emulated/0/Download/a.txt"}}""",
            ),
        )
        assertEquals(
            Event.Working("unzip -o a.zip -d /storage/emulated/0/Download"),
            Protocol.decode(
                """{"type":"tool_execution_start","toolName":"bash","args":{"command":"unzip -o a.zip -d /storage/emulated/0/Download"}}""",
            ),
        )
        // Still nothing for the end of a call: the word is replaced by the next one.
        assertNull(Protocol.decode("""{"type":"tool_execution_end","toolName":"bash"}"""))
    }

    @Test
    fun `successful command responses are silent`() {
        assertNull(Protocol.decode("""{"id":"p1","type":"response","command":"prompt","success":true}"""))
    }

    @Test
    fun `failed command responses become prose`() {
        val e = Protocol.decode("""{"type":"response","command":"set_model","success":false,"error":"Model not found"}""")
        assertEquals(Event.Failed("Model not found"), e)
    }

    @Test
    fun `confirm carries its id and words`() {
        val e =
            Protocol.decode(
                """{"type":"extension_ui_request","id":"uuid-2","method":"confirm","title":"Delete 412 files?","message":"You can undo this."}""",
            )
        assertEquals(
            Event.Confirm("uuid-2", "Delete 412 files?", "You can undo this."),
            e,
        )
    }

    @Test
    fun `settle is reported`() {
        val e = Protocol.decode("""{"type":"agent_settled","aborted":false}""")
        assertEquals(Event.Settled, e)
    }
}

class FramerTest {
    private fun feed(
        framer: Framer,
        s: String,
    ) = framer.feed(s.toByteArray(Charsets.UTF_8), s.toByteArray(Charsets.UTF_8).size)

    @Test
    fun `splits records on LF`() {
        val f = Framer()
        assertEquals(listOf("""{"a":1}""", """{"b":2}"""), feed(f, "{\"a\":1}\n{\"b\":2}\n"))
    }

    @Test
    fun `accepts CRLF`() {
        val f = Framer()
        assertEquals(listOf("""{"a":1}"""), feed(f, "{\"a\":1}\r\n"))
    }

    @Test
    fun `does not split on unicode line separators`() {
        val f = Framer()
        val record = "{\"delta\":\"a\u2028b\u2029c\"}"
        assertEquals(listOf(record), feed(f, "$record\n"))
    }

    @Test
    fun `reassembles a record split across reads`() {
        val f = Framer()
        assertEquals(emptyList<String>(), feed(f, """{"delt"""))
        assertEquals(listOf("""{"delta":"hi"}"""), feed(f, "a\":\"hi\"}\n"))
    }

    @Test
    fun `ignores blank lines`() {
        val f = Framer()
        assertEquals(emptyList<String>(), feed(f, "\n\r\n"))
    }

    @Test
    fun `handles multibyte characters across a split`() {
        val f = Framer()
        val whole = """{"delta":"héllo → ✓"}""".toByteArray(Charsets.UTF_8)
        val cut = 14
        assertTrue(f.feed(whole.copyOfRange(0, cut), cut).isEmpty())
        val rest = whole.copyOfRange(cut, whole.size)
        assertEquals(listOf("""{"delta":"héllo → ✓"}"""), f.feed(rest + '\n'.code.toByte(), rest.size + 1))
    }
}
