package dev.david

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedOutputStream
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
    private val roots: List<String>,
    private val session: String? = null,
    private val media: MediaSelection = MediaSelection(),
) : Closeable {
    // Exec'd from nativeLibraryDir, which is the only writable-adjacent path Android
    // still allows exec from on targetSdk 35. The filesDir fallback keeps the 28
    // variant working.
    private val node =
        File(nativeLib, "libnode.so").takeIf { it.isFile }
            ?: File(root, "usr/bin/node")
    private val cli = File(root, "pi/cli.js")
    private val libs = File(root, "usr/lib")
    private val ca = File(root, "usr/ca.pem")
    private val home = File(root, "home")
    private val tmp = File(root, "tmp")

    /** OpenRouter is the only provider here that serves image, audio and video. */
    private val isOpenRouter = apiKey.startsWith("sk-or-v1-")

    private val mediaArgs =
        if (isOpenRouter) listOf("-e", File(root, "ext/media.js").path) else emptyList()

    private val tools =
        "read,bash,edit,write,find,grep,ls,put_it_back,open_link,check_link,find_apps,open_file,share_file,run_in_background" +
            if (isOpenRouter) ",make_image,make_audio,make_music,make_video,set_media_location" else ""

    /** Reopening a conversation is a fresh process pointed at its file, not a command:
     * switch_session never answers on this engine. */
    private val sessionArgs = if (session != null) listOf("--session", session) else emptyList()

    private val args =
        listOf(
            node.path,
            cli.path,
            "--mode",
            "rpc",
            "--provider",
            "openrouter",
            "--model",
            model,
            "--api-key",
            apiKey,
            // Replace the coding-agent prompt outright. If tool use degrades, switch to
            // --append-system-prompt; that experiment is the point of M0.
            "--system-prompt",
            SystemPrompt.TEXT,
            // put_it_back is a custom tool from the guard; an allowlist would hide it.
            "--tools",
            tools,
            "--agent-dir",
            File(root, "agent").path,
            "--session-dir",
            File(root, "sessions").path,
            *sessionArgs.toTypedArray(),
            *mediaArgs.toTypedArray(),
            "-e",
            File(root, "ext/jobs.js").path,
            "-e",
            File(root, "ext/open.js").path,
            // Discovery off, so a stray extension in the user's ~/.pi cannot load (and
            // cannot fail for want of jiti); ours is passed explicitly.
            "--no-extensions",
            "-e",
            File(root, "ext/guard.js").path,
            "--no-mcp",
            // Skills live in filesDir and are the app's own; discovery elsewhere stays off.
            "--skill",
            File(root, "skills").path,
        )

    private var process: Process? = null
    private var stdin: BufferedOutputStream? = null
    private var ids = 0

    /** Command responses, keyed by id. Anything not asked for here never reaches the UI. */
    private val pending = mutableMapOf<String, CompletableDeferred<JSONObject>>()

    data class Turn(
        val user: Boolean,
        val text: String,
    )

    fun missingRuntime(): String? =
        when {
            !node.isFile -> "node missing at ${node.path}"
            !node.canExecute() -> "node present but not executable at ${node.path}"
            !cli.isFile -> "pi bundle missing at ${cli.path}"
            else -> null
        }

    fun start() {
        check(process == null) { "already started" }
        home.mkdirs()
        tmp.mkdirs()
        File(root, "skills").mkdirs()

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
            // The gate's only configuration: which folders the agent may touch.
            put("DAVID_ROOTS", roots.joinToString(":"))
            // The media tools read this rather than scraping argv.
            put("OPENROUTER_API_KEY", apiKey)
            put("DAVID_MODEL_IMAGE", media.image)
            put("DAVID_MODEL_AUDIO", media.audio)
            put("DAVID_MODEL_MUSIC", media.music)
            put("DAVID_MODEL_VIDEO", media.video)
            // Per-conversation choice of where generated media goes.
            put(
                "DAVID_MEDIA_STATE",
                File(root, "media/${session?.let { File(it).nameWithoutExtension } ?: "default"}.json").path,
            )
            put("DAVID_UNDO", File(root, "undo").path)
            // Where a tool asks for a link to be opened; the app answers in the same folder.
            put("DAVID_OPEN", File(root, "open").path)
            // Python's prefix is the asset tree, not the launcher's directory. Its stdlib
            // and site-packages therefore live under filesDir, which is writable.
            put("PYTHONHOME", File(root, "usr").path)
            put("PATH", File(root, "usr/bin").path + ":" + (System.getenv("PATH") ?: "/system/bin"))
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
    fun events(): Flow<Event> =
        flow {
            val out = process?.inputStream ?: return@flow
            val buf = ByteArray(8 * 1024)
            val framer = Framer()

            // A switch destroys this process while the reader is blocked in read(), which
            // throws InterruptedIOException. That is a normal end, not a failure.
            try {
                while (true) {
                    val n = out.read(buf)
                    if (n < 0) break
                    for (record in framer.feed(buf, n)) {
                        // Command replies carry the id they answer. Without this every
                        // request() waited out its ten second timeout, which is why a new
                        // chat or a switch felt like the app was thinking.
                        runCatching { JSONObject(record) }.getOrNull()?.let { o ->
                            if (o.optString("type") == "response") {
                                pending.remove(o.optString("id"))?.complete(o)
                            }
                        }
                        Protocol.decode(record)?.let { emit(it) }
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "reader ended: ${e.javaClass.simpleName}")
            }
        }

    fun prompt(text: String) {
        ids += 1
        send(JSONObject().put("id", "p$ids").put("type", "prompt").put("message", text))
    }

    /** Resets the engine's session and waits for the engine to confirm it. */
    suspend fun newSession(): JSONObject = request("new_session")

    suspend fun switchSession(path: String): JSONObject = request("switch_session", "sessionPath" to path)

    /** Reads the current conversation back out, for the transcript after a switch. */
    suspend fun history(): List<Turn> {
        val response = request("get_messages")
        val messages = response.optJSONObject("data")?.optJSONArray("messages") ?: return emptyList()
        return (0 until messages.length()).mapNotNull { i ->
            val message = messages.optJSONObject(i) ?: return@mapNotNull null
            val role = message.optString("role")
            if (role != "user" && role != "assistant") return@mapNotNull null
            val text = Sessions.textOf(message).trim()
            if (text.isEmpty()) null else Turn(role == "user", text)
        }
    }

    private suspend fun request(
        type: String,
        vararg fields: Pair<String, Any>,
    ): JSONObject {
        ids += 1
        val id = "c$ids"
        val deferred = CompletableDeferred<JSONObject>()
        pending[id] = deferred
        val command = JSONObject().put("id", id).put("type", type)
        for ((key, value) in fields) command.put(key, value)
        send(command)
        return withTimeoutOrNull(10_000) { deferred.await() }
            ?: JSONObject().put("success", false).put("error", "no answer from the engine")
    }

    fun answer(
        id: String,
        yes: Boolean,
    ) {
        send(JSONObject().put("type", "extension_ui_response").put("id", id).put("confirmed", yes))
    }

    fun stop() {
        send(JSONObject().put("type", "abort"))
    }

    private fun send(record: JSONObject) {
        val s =
            stdin ?: run {
                val p = process ?: return
                BufferedOutputStream(p.outputStream).also { stdin = it }
            }
        synchronized(this) {
            s.write(record.toString().toByteArray(Charsets.UTF_8))
            s.write('\n'.code)
            s.flush()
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
    }
}
