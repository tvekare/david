package dev.david

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LedgerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun job(vararg done: String) =
        Ledger.Job(
            id = "j1",
            argv = listOf("ffmpeg", "-i", "a.m4a", "a.mp3"),
            dir = "/storage/emulated/0/Music",
            items = listOf("a.m4a", "b.m4a", "c.m4a"),
            done = done.toList(),
            staging = "/data/data/dev.david/files/jobs/j1",
        )

    @Test
    fun `a job survives a round trip`() {
        val file = temp.newFile("j1.json")
        Ledger.write(file, job("a.m4a"))
        val read = Ledger.read(file)
        assertEquals(job("a.m4a"), read)
    }

    @Test
    fun `resume starts at the first unfinished item`() {
        assertEquals("b.m4a", Ledger.next(job("a.m4a")))
        assertEquals("a.m4a", Ledger.next(job()))
    }

    @Test
    fun `a finished job has nothing left`() {
        val finished = job("a.m4a", "b.m4a", "c.m4a")
        assertTrue(finished.finished)
        assertNull(Ledger.next(finished))
    }

    @Test
    fun `marking the same item twice does not duplicate it`() {
        val once = Ledger.withDone(job(), "a.m4a")
        val twice = Ledger.withDone(once, "a.m4a")
        assertEquals(listOf("a.m4a"), twice.done)
    }

    @Test
    fun `a corrupt or missing ledger reads as nothing`() {
        assertNull(Ledger.read(temp.newFile("bad.json").apply { writeText("{not json") }))
        assertNull(Ledger.read(temp.root.resolve("absent.json")))
    }

    @Test
    fun `an empty item list counts as finished`() {
        val empty = job().copy(items = emptyList())
        assertTrue(empty.finished)
    }
}
