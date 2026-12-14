package dev.david

import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File

/**
 * One long-lived `pi --mode rpc` process.
 *
 * The protocol is JSONL on stdin/stdout. Records are framed on LF only — never on
 * U+2028/U+2029, which are legal inside JSON strings — so we read raw bytes and split
 * ourselves rather than handing stdout to a line reader.
 *
 * Anything the user should not see (tool execution, queueing, retries, token counts)
 * is dropped in [decode] and never reaches the UI.
 */
class Agent(
    private val root: File,
    private val nativeLib: File,
    private val apiKey: String,
    private val model: String,
) : Closeable {

    sealed interface Event {
        data class Delta(val text: String) : Event
        data class Confirm(val id: String, val title: String, val message: String) : Event
        data class Failed(val reason: String) : Event
        data object Settled : Event
    }

    // Exec'd from nativeLibraryDir, which is the only writable-adjacent path Android
    // still allows exec from on targetSdk 35. The filesDir fallback keeps the 28
    // variant working.
    private val node = File(nativeLib, "libnode.so").takeIf { it.isFile }
        ?: File(root, "usr/bin/node")
    private val cli = File(root, "pi/cli.js")
    private val libs = File(root, "usr/lib")
    private val ca = File(root, "usr/ca.pem")
    private val home = File(root, "home")
    private val tmp = File(root, "tmp")

    private val args = listOf(
        node.path,
        cli.path,
        "--mode", "rpc",
        "--provider", "openrouter",
        "--model", model,
        "--api-key", apiKey,
        // Replace the coding-agent prompt outright. If tool use degrades, switch to
        // --append-system-prompt; that experiment is the point of M0.
        "--system-prompt", SystemPrompt.TEXT,
        "--tools", "read,bash,edit,write,find,grep,ls",
        "--agent-dir", File(root, "agent").path,
        "--session-dir", File(root, "sessions").path,
        "--no-extensions",   // until the approval extension exists
        "--no-mcp",
        "--no-skills",
    )

    private var process: Process? = null
    private var stdin: BufferedOutputStream? = null
    private var ids = 0

    fun missingRuntime(): String? = when {
        !node.isFile -> "node missing at ${node.path}"
        !node.canExecute() -> "node present but not executable at ${node.path}"
        !cli.isFile -> "pi bundle missing at ${cli.path}"
        else -> null
    }

    fun start() {
        check(process == null) { "already started" }
        home.mkdirs()
        tmp.mkdirs()

        val pb = ProcessBuilder(args)
        pb.directory(root)
        pb.environment().apply {
            put("HOME", home.path)
            put("TMPDIR", tmp.path)
            // LD_LIBRARY_PATH is searched before node's baked-in RUNPATH, which points
            // at Termux's prefix. Loading libs from filesDir is dlopen, not execve, so
            // it is allowed on 35.
            put("LD_LIBRARY_PATH", libs.path)
            put("SSL_CERT_FILE", ca.path)
            put("NODE_EXTRA_CA_CERTS", ca.path)
            // Termux's openssl has OPENSSLDIR baked to /data/data/com.termux/files/usr/etc/tls
            // and node refuses to start when it cannot read that config.
            put("OPENSSL_CONF", File(root, "usr/openssl.cnf").path)
        }
        val p = pb.start()
        process = p

        // Nothing reads stderr -> pi writes diagnostics into a pipe nobody drains, and
        // once 64 KB accumulates node blocks mid-run. It is also the only view we get
        // on-device, so it goes to logcat.
        Thread({
            val buf = ByteArray(4 * 1024)
            try {
                val err = p.errorStream
                while (true) {
                    val n = err.read(buf)
                    if (n < 0) break
                    Log.w(TAG, String(buf, 0, n).trimEnd())
                }
            } catch (e: Exception) {
                Log.w(TAG, "stderr drain ended", e)
            }
        }, "pi-stderr").apply { isDaemon = true }.start()
    }

    /** Reads until the process exits. Collect once, on IO. */
    fun events(): Flow<Event> = flow {
        val out = process?.inputStream ?: return@flow
        val buf = ByteArray(8 * 1024)
        val line = ByteArrayOutputStream(4 * 1024)

        while (true) {
            val n = out.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                if (buf[i] == LF) {
                    val text = line.toString("UTF-8").removeSuffix("\r")
                    line.reset()
                    if (text.isNotBlank()) decode(text)?.let { emit(it) }
                } else {
                    line.write(buf[i].toInt())
                }
            }
        }
    }

    fun prompt(text: String) {
        ids += 1
        send(JSONObject().put("id", "p$ids").put("type", "prompt").put("message", text))
    }

    fun answer(id: String, yes: Boolean) {
        send(JSONObject().put("type", "extension_ui_response").put("id", id).put("confirmed", yes))
    }

    fun stop() {
        send(JSONObject().put("type", "abort"))
    }

    private fun send(record: JSONObject) {
        val s = stdin ?: run {
            val p = process ?: return
            BufferedOutputStream(p.outputStream).also { stdin = it }
        }
        synchronized(this) {
            s.write(record.toString().toByteArray(Charsets.UTF_8))
            s.write(LF.toInt())
            s.flush()
        }
    }

    private fun decode(json: String): Event? {
        val o = JSONObject(json)
        return when (o.optString("type")) {
            "message_update" -> {
                val u = o.optJSONObject("assistantMessageEvent") ?: return null
                if (u.optString("type") == "text_delta") Event.Delta(u.optString("delta")) else null
            }
            "agent_settled" -> Event.Settled
            "extension_ui_request" ->
                if (o.optString("method") == "confirm") {
                    Event.Confirm(o.optString("id"), o.optString("title"), o.optString("message"))
                } else {
                    null // notify / select / input are not part of the minimal UI
                }
            "response" ->
                if (o.optBoolean("success", true)) null else Event.Failed(o.optString("error"))
            else -> null
        }
    }

    override fun close() {
        runCatching { stdin?.close() }
        stdin = null
        runCatching { process?.destroy() }
        process = null
        Log.i(TAG, "agent closed")
    }

    companion object {
        const val TAG = "david"
        private const val LF = '\n'.code.toByte()
    }
}
