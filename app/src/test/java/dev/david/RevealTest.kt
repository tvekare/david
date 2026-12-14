package dev.david

import org.junit.Assert.assertEquals
import org.junit.Test

class RevealTest {
    private val epoch = 1_767_600_000_000L

    @Test
    fun `nothing is visible before its turn`() {
        assertEquals(0f, Reveal.alpha(0, 0, 10), 0.001f)
        assertEquals(0f, Reveal.alpha(5, 5, 10), 0.001f)
    }

    @Test
    fun `a letter finishes after its fade`() {
        assertEquals(1f, Reveal.alpha(Reveal.FADE_MS + 1L, 0, 10), 0.001f)
    }

    @Test
    fun `elapsed time survives epoch-scale timestamps`() {
        // The bug that made the chat look dead: millisecond timestamps were held in an Int,
        // so `now - createdAt` truncated and every letter stayed at alpha 0. Elapsed must be
        // Long arithmetic, and a zero difference must still mean "nothing has arrived".
        val length = 30
        val createdAt = epoch
        val atStart = epoch - createdAt
        val atEnd = (epoch + Reveal.total(length)) - createdAt

        assertEquals(0L, atStart)
        assertEquals(0f, Reveal.alpha(atStart, 0, length), 0.001f)
        assertEquals(length, Reveal.visible(atEnd, length))
        assertEquals(1f, Reveal.alpha(atEnd, length - 1, length), 0.001f)
    }

    @Test
    fun `negative elapsed never reveals anything`() {
        assertEquals(0, Reveal.visible(-5_000, 30))
        assertEquals(0f, Reveal.alpha(-5_000, 0, 30), 0.001f)
    }

    @Test
    fun `visible count only grows and stops at the length`() {
        val length = 25
        var previous = -1
        for (t in 0..Reveal.total(length) + 200 step 7) {
            val v = Reveal.visible(t.toLong(), length)
            assert(v >= previous) { "went backwards at $t" }
            previous = v
        }
        assertEquals(length, Reveal.visible(Reveal.total(length).toLong() + 1, length))
    }

    @Test
    fun `every letter finishes within the schedule`() {
        val length = 120
        assertEquals(1f, Reveal.alpha(Reveal.total(length).toLong(), length - 1, length), 0.001f)
    }
}
