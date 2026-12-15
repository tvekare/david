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

            "tool_execution_start" -> Event.Working(wordFor(o.optString("toolName")))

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

/** A tool name is jargon; the user gets a verb. */
private fun wordFor(tool: String): String =
    when (tool) {
        "bash" -> "running"
        "read", "find", "grep", "ls" -> "looking"
        "write", "edit" -> "writing"
        "make_image" -> "drawing"
        "make_audio" -> "recording"
        "make_music" -> "composing"
        "make_video" -> "rendering"
        "run_in_background" -> "queueing"
        "put_it_back" -> "restoring"
        "set_media_location" -> "moving"
        else -> "working"
    }
