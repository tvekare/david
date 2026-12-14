package dev.david

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Past conversations, read straight off disk — pi already writes them as JSONL. */
object Sessions {
    data class Item(
        val file: File,
        val title: String,
        val at: Long,
    )

    fun list(root: File): List<Item> =
        File(root, "sessions")
            .listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }
            .orEmpty()
            .map { Item(it, title(it), it.lastModified()) }
            .sortedByDescending { it.at }

    private fun title(file: File): String {
        var found = "Chat"
        runCatching {
            file.useLines { lines ->
                for (line in lines.take(80)) {
                    val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    if (o.optString("type") != "message") continue
                    val message = o.optJSONObject("message") ?: continue
                    if (message.optString("role") != "user") continue
                    val text = textOf(message)
                    if (text.isNotBlank()) {
                        found = text.trim().replace(Regex("\\s+"), " ").take(70)
                        return@useLines
                    }
                }
            }
        }
        return found
    }

    data class Turn(
        val user: Boolean,
        val text: String,
    )

    /** Title for a session path, used by notifications. */
    fun titleOf(path: String): String {
        val file = File(path)
        return runCatching { title(file) }.getOrDefault(file.nameWithoutExtension)
    }

    /** The conversation as the app should draw it, straight from the JSONL. */
    fun history(file: File): List<Turn> {
        val out = ArrayList<Turn>()
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    if (o.optString("type") != "message") continue
                    val message = o.optJSONObject("message") ?: continue
                    val role = message.optString("role")
                    if (role != "user" && role != "assistant") continue
                    val text = textOf(message).trim()
                    if (text.isNotEmpty()) out += Turn(role == "user", text)
                }
            }
        }
        return out
    }

    /**
     * Content arrives three ways in practice: a plain string, an array of blocks, or a
     * string that *contains* the serialized block array. That last one is what pi writes
     * for a user message, and it is why titles first read `[{"type":"text",...}]`.
     */
    fun textOf(message: JSONObject): String {
        val raw = message.opt("content") ?: return ""
        return when (raw) {
            is JSONArray -> blocks(raw)
            is JSONObject -> blocks(JSONArray().put(raw))
            is String -> {
                val text = raw.trim()
                when {
                    text.startsWith("[") ->
                        runCatching { blocks(JSONArray(text)) }.getOrNull()?.ifBlank { raw } ?: raw
                    text.startsWith("{") ->
                        runCatching { blocks(JSONArray().put(JSONObject(text))) }
                            .getOrNull()
                            ?.ifBlank { raw } ?: raw
                    else -> raw
                }
            }
            else -> ""
        }
    }

    private fun blocks(array: JSONArray): String =
        (0 until array.length())
            .mapNotNull { i -> array.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() } }
            .joinToString(" ")
}
