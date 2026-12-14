package dev.david

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * Skills are pi's own concept: a directory with a SKILL.md in it. The app only ever
 * *reads* them — editing a skill is the agent's job, not a settings screen's.
 */
object Skills {
    data class Item(
        val dir: File,
        val name: String,
        val description: String,
    ) {
        val file: File get() = File(dir, "SKILL.md")
    }

    fun list(root: File): List<Item> =
        File(root, "skills")
            .listFiles { f -> f.isDirectory && File(f, "SKILL.md").isFile }
            .orEmpty()
            .map { dir ->
                val text = runCatching { File(dir, "SKILL.md").readText() }.getOrDefault("")
                val name = frontmatter(text, "name") ?: dir.name
                val description = frontmatter(text, "description") ?: firstLine(text)
                Item(dir, name, description)
            }.sortedBy { it.name.lowercase() }

    /** The three lines of YAML these files actually have. Not a YAML parser. */
    private fun frontmatter(
        text: String,
        key: String,
    ): String? {
        val body = text.trimStart()
        if (!body.startsWith("---")) return null
        val end = body.indexOf("\n---", startIndex = 3)
        if (end < 0) return null
        for (line in body.substring(3, end).lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("$key:")) continue
            return trimmed
                .removePrefix("$key:")
                .trim()
                .trim('"', '\'')
                .ifBlank { null }
        }
        return null
    }

    /** A directory name that is safe and stable, derived from the skill's name. */
    fun slug(raw: String): String =
        raw
            .lowercase()
            .map { if (it.isLetterOrDigit()) it else '-' }
            .joinToString("")
            .replace(Regex("-+"), "-")
            .trim('-')
            .ifBlank { "skill" }

    fun nameOf(
        text: String,
        filename: String,
    ): String = frontmatter(text, "name") ?: filename.substringBeforeLast('.')

    /**
     * Copies a chosen file into the skills directory. Importing a skill is installing
     * someone else's instructions, so the caller asks first.
     */
    fun install(
        context: Context,
        root: File,
        uri: Uri,
    ): String {
        val text =
            context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: error("Couldn't read that file")

        val filename = uri.lastPathSegment?.substringAfterLast('/') ?: "skill.md"
        val name = nameOf(text, filename)
        val dir = File(File(root, "skills"), slug(name))
        dir.mkdirs()
        File(dir, "SKILL.md").writeText(text)
        return name
    }

    /** The prose, without the YAML header that is already shown as title and summary. */
    fun body(text: String): String {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("---")) return trimmed
        val end = trimmed.indexOf("\n---", startIndex = 3)
        if (end < 0) return trimmed
        return trimmed.substring(end + 4).trimStart()
    }

    private fun firstLine(text: String): String =
        text
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("---") && !it.contains(":") }
            ?: "No description"
}
