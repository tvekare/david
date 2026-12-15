package dev.david

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The record of a long job: what it was asked to do, the work it enumerated, and which of
 * that work is finished.
 *
 * Written before the first item runs and updated as each one completes, so a kill leaves a
 * usable record rather than a half-truth. Output is staged, never written straight into the
 * user's folder, which is what makes resuming a chunk safe.
 */
object Ledger {
    data class Job(
        val id: String,
        val argv: List<String>,
        val dir: String,
        val items: List<String>,
        val done: List<String> = emptyList(),
        val staging: String,
    ) {
        val finished: Boolean get() = remaining.isEmpty()
        val remaining: List<String> get() = items.filterNot { done.contains(it) }
    }

    fun read(file: File): Job? =
        runCatching {
            val o = JSONObject(file.readText())
            Job(
                id = o.getString("id"),
                argv = o.getJSONArray("argv").toStringList(),
                dir = o.getString("dir"),
                items = o.getJSONArray("items").toStringList(),
                done = o.optJSONArray("done")?.toStringList() ?: emptyList(),
                staging = o.getString("staging"),
            )
        }.getOrNull()

    fun write(
        file: File,
        job: Job,
    ) {
        val o =
            JSONObject()
                .put("id", job.id)
                .put("argv", JSONArray(job.argv))
                .put("dir", job.dir)
                .put("items", JSONArray(job.items))
                .put("done", JSONArray(job.done))
                .put("staging", job.staging)
        file.parentFile?.mkdirs()
        file.writeText(o.toString())
    }

    /** The first item nobody has finished yet, or null when there is nothing left. */
    fun next(job: Job): String? = job.remaining.firstOrNull()

    fun withDone(
        job: Job,
        item: String,
    ): Job = if (job.done.contains(item)) job else job.copy(done = job.done + item)

    private fun JSONArray.toStringList(): List<String> = (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotEmpty() } }
}
