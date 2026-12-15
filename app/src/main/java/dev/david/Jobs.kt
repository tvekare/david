package dev.david

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs the work a ledger describes, one enumerated item at a time.
 *
 * A producer (a media tool, or the shell for a long batch) writes the ledger; this executes
 * it. Each item is a command whose argv may contain `{}`, replaced by the item. Anything the
 * command stages under `staging/<item basename>` is moved into the job's folder only after
 * that item succeeds, so a kill never leaves partial output where the user would see it.
 */
object Jobs {
    data class Progress(
        val finished: Int,
        val remaining: Int,
    )

    fun dir(root: File): File = File(root, "jobs")

    fun load(root: File): List<Pair<File, Ledger.Job>> =
        dir(root)
            .listFiles { f -> f.isFile && f.name.endsWith(".json") }
            .orEmpty()
            .mapNotNull { file -> Ledger.read(file)?.let { file to it } }

    fun unfinished(root: File): List<Pair<File, Ledger.Job>> = load(root).filter { (_, job) -> !job.finished }

    /** Runs whatever is left, updating the ledger after every item. */
    suspend fun run(
        root: File,
        file: File,
        job: Ledger.Job,
        onProgress: (Progress) -> Unit = {},
    ): Ledger.Job =
        withContext(Dispatchers.IO) {
            var current = job
            for (item in job.remaining) {
                val ok = execute(current, item)
                // A failed item stays unfinished; the ledger is the record, so nothing here
                // needs to log.
                if (!ok) continue
                moveStaged(current, item)
                current = Ledger.withDone(current, item)
                Ledger.write(file, current)
                onProgress(Progress(current.done.size, current.remaining.size))
            }
            current
        }

    private fun execute(
        job: Ledger.Job,
        item: String,
    ): Boolean =
        runCatching {
            val command = job.argv.map { it.replace("{}", item) }
            // The destination may not exist yet on a first run, and ProcessBuilder refuses
            // a working directory that is missing.
            val dir = File(job.dir)
            dir.mkdirs()
            val process = ProcessBuilder(command).directory(dir).start()
            process.inputStream.close()
            process.errorStream.close()
            process.waitFor() == 0
        }.getOrDefault(false)

    private fun moveStaged(
        job: Ledger.Job,
        item: String,
    ) {
        val name = item.substringAfterLast('/')
        val staged = File(job.staging, name)
        val target = File(job.dir, name)
        runCatching {
            if (!staged.isFile) return
            target.parentFile?.mkdirs()
            staged.copyTo(target, overwrite = true)
            staged.delete()
        }
    }
}
