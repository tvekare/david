package dev.david

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarksTest {
    @Test
    fun `a finished run for the chat on screen is not unread`() {
        assertFalse(Marks.shouldMark("/s/a.jsonl", "/s/a.jsonl"))
    }

    @Test
    fun `a finished run for another chat is unread`() {
        assertTrue(Marks.shouldMark("/s/b.jsonl", "/s/a.jsonl"))
    }

    @Test
    fun `a run with no session path cannot be marked`() {
        assertFalse(Marks.shouldMark("", "/s/a.jsonl"))
        assertFalse(Marks.shouldMark("", null))
    }

    @Test
    fun `nothing on screen means anything finished is unread`() {
        assertTrue(Marks.shouldMark("/s/a.jsonl", null))
        assertTrue(Marks.shouldMark("/s/a.jsonl", ""))
    }
}
