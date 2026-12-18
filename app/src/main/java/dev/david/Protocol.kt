package dev.david

import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** What the UI is allowed to know about. Everything else is dropped in [decode]. */
sealed interface Event {
    data class Delta(
        val text: String,
    ) : Event

    data class Confirm(
        val id: String,
        val title: String,
        val message: String,
    ) : Event

    data class Failed(
        val reason: String,
    ) : Event

    data object Settled : Event

    /** One word for what the agent is doing, so waiting is not blind. */
    data class Working(
        val word: String,
    ) : Event
}

/**
 * Splits pi's stdout into JSONL records on LF only.
 *
 * U+2028 and U+2029 are legal inside JSON strings, so nothing that treats them as line
 * endings may be used here. Byte-level, no charset decoding until a full record exists.
 */
class Framer {
    private val pending = ByteArrayOutputStream(4096)

    fun feed(
        buf: ByteArray,
        len: Int,
    ): List<String> {
        val records = ArrayList<String>(2)
        for (i in 0 until len) {
            val b = buf[i]
            if (b == LF) {
                val text = pending.toString("UTF-8").removeSuffix("\r")
                pending.reset()
                if (text.isNotBlank()) records.add(text)
            } else {
                pending.write(b.toInt())
            }
        }
        return records
    }

    private companion object {
        val LF = '\n'.code.toByte()
    }
}

object Protocol {
    /**
     * Returns null for records the user must never see: tool execution, queueing,
     * retries, thinking deltas, token accounting, and successful command responses.
     */
    fun decode(json: String): Event? {
        val o = JSONObject(json)
        return when (o.optString("type")) {
            "message_update" -> {
                val update = o.optJSONObject("assistantMessageEvent") ?: return null
                // thinking_delta shares the stream and precedes text_delta; it is both
                // plumbing and private reasoning.
                if (update.optString("type") == "text_delta") {
                    Event.Delta(update.optString("delta"))
                } else {
                    null
                }
            }

            "tool_execution_start" ->
                Event.Working(
                    wordFor(
                        o.optString("toolName"),
                        o.optJSONObject("args") ?: o.optJSONObject("input"),
                    ),
                )

            "agent_settled" -> Event.Settled

            "extension_ui_request" ->
                if (o.optString("method") == "confirm") {
                    Event.Confirm(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        message = o.optString("message"),
                    )
                } else {
                    null // notify / select / input are not part of the minimal UI
                }

            "response" ->
                if (o.optBoolean("success", true)) null else Event.Failed(o.optString("error"))

            else -> null
        }
    }
}

/** A tool name is jargon; the user gets a verb and the thing it is acting on. */
private fun wordFor(
    tool: String,
    input: org.json.JSONObject?,
): String =
    when (tool) {
        "read", "ls", "find", "grep" -> "looking in " + containerName(input?.optString("path") ?: "")
        // The command itself, shortened: a status line that says "running" says nothing.
        "bash" ->
            (input?.optString("command") ?: "")
                .trim()
                .lineSequence()
                .firstOrNull()
                ?.take(70)
                ?.takeIf { it.isNotBlank() }
                ?: "running a command"
        "write" -> "writing " + fileName(input?.optString("path"))
        "edit" -> "editing " + fileName(input?.optString("path"))
        "share_file" -> "sharing " + fileName(input?.optString("path"))
        "open_file" -> "opening " + fileName(input?.optString("path"))
        "make_image" -> "drawing"
        "make_audio" -> "recording"
        "make_music" -> "composing"
        "make_video" -> "rendering"
        "run_in_background" -> "queueing"
        "put_it_back" -> "restoring"
        "open_link" -> "opening a link"
        "check_link" -> "checking a link"
        "find_apps" -> "looking at your apps"
        "set_media_location" -> "moving"
        else -> "working"
    }

/** Just the name: which file is being changed matters, the folder usually does not. */
private fun fileName(path: String?): String = path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "a file"

/** The folder a path names, as a person would say it. */
private fun containerName(path: String): String {
    if (path.isBlank()) return "your files"
    val inside = path.substringAfter("/storage/emulated/0/", "")
    if (inside.isNotBlank()) return inside.substringBefore('/')
    return path.substringAfterLast('/').ifBlank { "your files" }
}

/** The first program in a command, as a verb the user would recognise. */
private fun verbFor(word: String?): String {
    val program = word?.substringAfterLast("/")?.takeIf { it.isNotBlank() && it != "cd" } ?: return "running"
    return when (program) {
        "unzip", "tar", "xz", "gunzip", "7z", "zstd" -> "unpacking"
        "zip", "gzip" -> "packing"
        "ffmpeg", "ffprobe", "convert", "magick" -> "converting"
        "wget", "curl", "yt-dlp", "gallery-dl", "aria2c" -> "downloading"
        "rm", "rmdir", "shred" -> "deleting"
        "mv" -> "moving"
        "cp" -> "copying"
        "mkdir", "touch" -> "creating"
        "grep", "rg", "find" -> "searching"
        "sed", "awk", "perl" -> "editing"
        "du", "df" -> "measuring"
        "unrar", "rar", "p7zip" -> "unpacking"
        "pdfunite", "pdftk", "qpdf" -> "merging"
        "git" -> "tidying up"
        "python", "python3", "node" -> "working through it"
        else -> "running $program"
    }
}
