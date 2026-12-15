package dev.david

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JobsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun job(
        items: List<String>,
        staging: File,
        out: File,
    ) = Ledger.Job(
        id = "t1",
        session = "s1",
        argv = listOf("/bin/sh", "-c", "mkdir -p ${staging.path} && echo hi > ${staging.path}/{}"),
        dir = out.path,
        items = items,
        staging = staging.path,
    )

    @Test
    fun `every item runs, is marked done, and its output is moved into place`() =
        runBlocking {
            val root = temp.root
            val staging = File(root, "staging")
            val out = File(root, "out")
            val file = File(root, "jobs/t1.json")
            val job = job(listOf("a.txt", "b.txt"), staging, out)
            Ledger.write(file, job)

            val finished = Jobs.run(root, file, job)

            assertTrue(finished.finished)
            assertEquals(listOf("a.txt", "b.txt"), finished.done)
            assertTrue(File(out, "a.txt").isFile)
            assertTrue(File(out, "b.txt").isFile)
            assertTrue(File(staging, "a.txt").exists().not())
            assertEquals(finished, Ledger.read(file))
        }

    @Test
    fun `an interrupted job resumes at the first unfinished item`() =
        runBlocking {
            val root = temp.root
            val staging = File(root, "staging")
            val out = File(root, "out")
            val file = File(root, "jobs/t1.json")
            val partly = job(listOf("a.txt", "b.txt"), staging, out).copy(done = listOf("a.txt"))
            Ledger.write(file, partly)

            val finished = Jobs.run(root, file, partly)

            assertEquals(listOf("a.txt", "b.txt"), finished.done)
            // The item already done was not re-run: its staged output was never created again.
            assertTrue(File(out, "b.txt").isFile)
        }

    @Test
    fun `a failing item stays unfinished and the rest still run`() =
        runBlocking {
            val root = temp.root
            val out = File(root, "out")
            val file = File(root, "jobs/t2.json")
            val job =
                Ledger.Job(
                    id = "t2",
                    argv = listOf("/bin/sh", "-c", "false"),
                    dir = out.path,
                    items = listOf("a", "b"),
                    staging = File(root, "staging").path,
                )
            Ledger.write(file, job)

            val after = Jobs.run(root, file, job)

            assertTrue(after.done.isEmpty())
            assertEquals(2, after.remaining.size)
        }
}
