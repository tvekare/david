package dev.david

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Chat(
    initialAgent: Agent? = null,
    private val scope: CoroutineScope,
    private val onEnd: () -> Unit = {},
    private val onSettled: () -> Unit = {},
    private val onBusy: (Boolean) -> Unit = {},
    private val onSwitch: (String) -> Unit = {},
    private val onAttention: () -> Unit = {},
) {
    private fun markBusy(value: Boolean) {
        if (busy == value) return
        busy = value
        onBusy(value)
    }

    class Bubble(
        val mine: Boolean,
        initial: String,
        val confirmId: String? = null,
        initialReveal: Boolean = true,
    ) {
        val id: Long = nextId++

        /** Wall-clock birth, so a reveal resumes rather than replaying after recomposition. */
        val createdAt: Long = System.currentTimeMillis()

        /** Cleared when the screen is re-entered, so nothing retypes itself. */
        var reveal by mutableStateOf(initialReveal)

        var text by mutableStateOf(initial)
        var answerable by mutableStateOf(confirmId != null)

        /** Markdown only once the letters have finished arriving; switching earlier shows the
         * rest of the answer in one jump. Restored history is already there. */
        var markdown by mutableStateOf(!initialReveal)
    }

    val bubbles = mutableStateListOf<Bubble>()
    var draft by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set

    /** One word for the current step, shown beside the dots. */
    var status by mutableStateOf<String?>(null)
        private set

    /** Whether this bubble is still being written; settled text renders as markdown. */
    fun streaming(bubble: Bubble): Boolean = current === bubble

    val usable: Boolean get() = agent != null

    /** Identity of the transcript, so switching chats can crossfade. */
    var sessionKey by mutableStateOf("current")

    private var current: Bubble? = null

    /** Observable: the field's enabled state depends on it, so it must notify. */
    private var agent: Agent? by mutableStateOf(initialAgent)

    /** A message typed before the engine was ready; sent the moment it is. */
    private var pending: String? = null
    private var collecting = false

    init {
        collect()
    }

    /** Attach a freshly started engine; the transcript may already be on screen. */
    fun attach(started: Agent) {
        agent = started
        collect()
        pending?.let { text ->
            pending = null
            started.prompt(text)
            startDeparture(text)
        }
    }

    private fun collect() {
        if (collecting) return
        val running = agent ?: return
        collecting = true
        scope.launch(Dispatchers.IO) {
            try {
                running.events().collect { e -> withContext(Dispatchers.Main) { on(e) } }
            } finally {
                collecting = false
                withContext(Dispatchers.Main) {
                    current = null
                    markBusy(false)
                    // The engine can be killed while the app is in the background (Android
                    // reaps an app's children once it is cached). The host decides.
                    onEnd()
                }
            }
        }
    }

    /**
     * The letters leave the field on the same schedule they arrive in the transcript:
     * same stagger, same fade, so the two are one movement rather than a clear and a
     * separate fade-in.
     */
    private fun startDeparture(text: String) {
        ghost = text
        ghostElapsed = 0
        gated = StringBuilder()
        scope.launch {
            // No frame clock out here (that is what crashed): wall clock and a frame-ish
            // delay is all this needs.
            val start = System.nanoTime()
            val total = Reveal.total(text.length)
            while (true) {
                val elapsed = ((System.nanoTime() - start) / 1_000_000L).toInt()
                ghostElapsed = elapsed
                if (elapsed >= total) break
                delay(16)
            }
            ghost = null

            // The send animation is over; only now may the answer start appearing.
            val arrived = gated ?: return@launch
            gated = null
            status = heldWord
            heldWord = null
            if (arrived.isNotEmpty()) {
                current = Bubble(mine = false, arrived.toString()).also { bubbles += it }
            }
            if (settlePending) {
                settlePending = false
                current = null
                status = null
                markBusy(false)
                onSettled()
            }
        }
    }

    /** Existing messages are done arriving; only new ones animate. */
    fun settleExisting() {
        bubbles.forEach { it.reveal = false }
    }

    /** Stop this runner's engine; the transcript stays in memory and on disk. */
    fun shutdown() {
        agent?.close()
        agent = null
        collecting = false
    }

    /** Stop the run: pi aborts the active turn and settles. */
    fun stop() {
        agent?.stop()
    }

    fun newChat() {
        sessionKey = "new-${System.nanoTime()}"
        bubbles.clear()
        current = null
        markBusy(false)
        val a = agent ?: return
        // Tracked, because a message sent right after this must wait for the reset: firing
        // both at once is what left a prompt unanswered.
        resetting =
            scope.launch {
                runCatching { a.newSession() }
                resetting = null
            }
    }

    /** Tell the engine what happened while it was not running, so its next turn has context. */
    fun tell(text: String) {
        agent?.takeIf { usable && !busy }?.prompt(text)
    }

    /** A line from the app itself, not the model: used when a resumed job finishes. */
    fun note(text: String) {
        bubbles += Bubble(mine = false, text, initialReveal = false)
    }

    /** Reopening is the host's job: it restarts the engine on that file. */
    fun open(path: String) = onSwitch(path)

    fun show(turns: List<Sessions.Turn>) {
        bubbles.clear()
        current = null
        turns.forEach { bubbles += Bubble(mine = it.user, it.text, initialReveal = false) }
    }

    /** The text leaving the field, and how far its departure has got. */
    var ghost by mutableStateOf<String?>(null)
    var ghostElapsed by mutableIntStateOf(0)

    /** Reply text that has arrived but must wait for the send animation to finish. */
    private var gated: StringBuilder? = null

    /** A word that arrived while the send animation was still running. */
    private var heldWord: String? = null
    private var settlePending = false

    /** The in-flight session reset, if any. Sends wait for it instead of racing it. */
    private var resetting: kotlinx.coroutines.Job? = null

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        bubbles += Bubble(mine = true, text)
        current = null
        markBusy(true)
        val reset = resetting
        if (reset != null) {
            scope.launch {
                reset.join()
                deliver(text)
            }
        } else {
            deliver(text)
        }
    }

    private fun deliver(text: String) {
        val a = agent
        if (a == null) {
            // The engine boots in the background; dropping the first message silently was
            // the worst possible answer to someone who just typed it.
            pending = text
            return
        }
        a.prompt(text)
        startDeparture(text)
    }

    fun answer(
        id: String,
        yes: Boolean,
    ) {
        agent?.answer(id, yes)
        bubbles.forEach { if (it.confirmId == id) it.answerable = false }
    }

    private fun on(e: Event) {
        when (e) {
            is Event.Delta -> {
                // Held back while the message is still leaving the field.
                val held = gated
                if (held != null) {
                    held.append(e.text)
                    return
                }

                val b =
                    current ?: Bubble(mine = false, "").also {
                        current = it
                        bubbles += it
                    }
                b.text += e.text
            }
            is Event.Working -> {
                if (gated != null) heldWord = e.word else status = e.word
            }

            Event.Settled -> {
                if (gated != null) {
                    settlePending = true
                    return
                }
                current?.let { done ->
                    val left = done.createdAt + Reveal.total(done.text.length) - System.currentTimeMillis()
                    if (left > 0) {
                        scope.launch {
                            delay(left)
                            done.markdown = true
                        }
                    } else {
                        done.markdown = true
                    }
                }
                current = null
                markBusy(false)
                onSettled()
            }
            is Event.Failed -> {
                current = null
                markBusy(false)
                bubbles += Bubble(mine = false, e.reason)
            }
            is Event.Confirm -> {
                onAttention()
                // The agent is blocked waiting for the answer; it is not "busy" thinking.
                current = null
                val body =
                    listOfNotNull(e.title.takeIf { it.isNotBlank() }, e.message.takeIf { it.isNotBlank() })
                        .joinToString("\n\n")
                bubbles += Bubble(mine = false, body, e.id)
            }
        }
    }

    companion object {
        private var nextId = 0L

        /** Used when the runtime or credentials are missing: says so, takes no input. */
        fun stub(
            notice: String,
            scope: CoroutineScope,
        ) = Chat(null, scope).apply { bubbles += Bubble(mine = false, notice) }
    }
}

object Reveal {
    const val FADE_MS = 200

    /** How many letters have finished arriving at [elapsedMs]. */
    fun visible(
        elapsedMs: Long,
        length: Int,
    ): Int = ((elapsedMs - FADE_MS) / stagger(length)).toInt().coerceIn(0, length)

    /** Opacity of letter [index], 0 before its turn and 1 once its fade is done. */
    fun alpha(
        elapsedMs: Long,
        index: Int,
        length: Int,
    ): Float =
        ((elapsedMs - index.toLong() * stagger(length)) / FADE_MS.toFloat())
            .coerceIn(0f, 1f)

    fun stagger(length: Int): Int = if (length <= 60) 18 else maxOf(4, 1000 / length)

    fun total(length: Int): Int = length * stagger(length) + FADE_MS
}

/** Nothing is still arriving after this; the animation loop then stops. */
private const val MAX_MS = 8000
