package dev.david

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transcript state. Deliberately the only state the UI has: bubbles, a draft, and
 * whether it is thinking. No tool list, no activity log, no status.
 */
class Chat(
    initialAgent: Agent? = null,
    private val scope: CoroutineScope,
    private val onEnd: () -> Unit = {},
    private val onSettled: () -> Unit = {},
    private val onBusy: (Boolean) -> Unit = {},
    private val onSwitch: (String) -> Unit = {},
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
    }

    val bubbles = mutableStateListOf<Bubble>()
    var draft by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set

    val usable: Boolean get() = agent != null

    /** Identity of the transcript, so switching chats can crossfade. */
    var sessionKey by mutableStateOf("current")

    private var current: Bubble? = null

    /** Observable: the field's enabled state depends on it, so it must notify. */
    private var agent: Agent? by mutableStateOf(initialAgent)
    private var collecting = false

    init {
        collect()
    }

    /** Attach a freshly started engine; the transcript may already be on screen. */
    fun attach(started: Agent) {
        agent = started
        collect()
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
            if (arrived.isNotEmpty()) {
                current = Bubble(mine = false, arrived.toString()).also { bubbles += it }
            }
            if (settlePending) {
                settlePending = false
                current = null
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

    fun newChat() {
        sessionKey = "new-${System.nanoTime()}"
        bubbles.clear()
        current = null
        markBusy(false)
        agent?.newSession()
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

    /** Transcript being replaced; drawn at falling opacity while the new one rises. */
    var outgoing by mutableStateOf<List<Bubble>?>(null)
        private set

    fun show(turns: List<Sessions.Turn>) {
        val previous = bubbles.toList()
        bubbles.clear()
        current = null
        turns.forEach { bubbles += Bubble(mine = it.user, it.text, initialReveal = false) }
        if (previous.isNotEmpty()) outgoing = previous
    }

    fun endSwap() {
        outgoing = null
    }

    /** Hand the transcript being replaced to the new chat, so the switch can mix them. */
    fun startFrom(previous: List<Bubble>) {
        if (previous.isNotEmpty()) outgoing = previous
    }

    /** The text leaving the field, and how far its departure has got. */
    var ghost by mutableStateOf<String?>(null)
    var ghostElapsed by mutableIntStateOf(0)

    /** Reply text that has arrived but must wait for the send animation to finish. */
    private var gated: StringBuilder? = null
    private var settlePending = false

    fun send() {
        val a = agent ?: return
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        bubbles += Bubble(mine = true, text)
        current = null
        markBusy(true)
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
            Event.Settled -> {
                if (gated != null) {
                    settlePending = true
                    return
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

private val FIELD_HEIGHT = 56.dp

/** The outlined field measures a little taller than its minimum; match it, or the tops
 * of the squircles and the box disagree by a few dp. */
private val BUTTON_HEIGHT = 60.dp

/** Three rows, always: the field never changes height, so nothing has to animate. */
private val FIELD_ROWS = 104.dp

@Composable
fun ChatScreen(
    chat: Chat,
    enterToSend: Boolean,
    onMenu: () -> Unit,
    alpha: Float = 1f,
) {
    Scaffold { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .imePadding(),
        ) {
            // Only the transcript fades: the composer is furniture and should stay put.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .alpha(alpha),
            ) {
                Transcript(chat, chat.sessionKey)
                // Text dissolves into the background instead of being cut off by the field.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(28.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                            ),
                        ),
                )
            }
            Composer(chat, enterToSend, onMenu)
        }
    }
}

@Composable
private fun Transcript(
    chat: Chat,
    sessionKey: String,
) {
    // Cross-fade of whole transcripts on a switch: the outgoing one is kept on screen and
    // dimmed while the incoming one rises, so there is never a blank moment.
    val mix = remember { Animatable(0f) }
    LaunchedEffect(chat.outgoing) {
        if (chat.outgoing != null) {
            mix.snapTo(0f)
            mix.animateTo(1f, tween(420))
            chat.endSwap()
        } else {
            mix.snapTo(1f)
        }
    }

    Box(Modifier.fillMaxWidth()) {
        // Sequential, not overlapping: the old text is fully gone before the new text
        // starts arriving. An overlap staggers when the two have different heights.
        chat.outgoing?.let { old ->
            BubbleList(chat, old, Modifier.alpha((1f - mix.value * 2f).coerceIn(0f, 1f)))
        }
        BubbleList(
            chat,
            chat.bubbles,
            Modifier.alpha(if (chat.outgoing != null) (mix.value * 2f - 1f).coerceIn(0f, 1f) else 1f),
        )
    }
}

@Composable
private fun BubbleList(
    chat: Chat,
    items: List<Chat.Bubble>,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()

    LazyColumn(
        state = list,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(items, key = { it.id }) { bubble ->
            BubbleRow(bubble) { id, yes -> chat.answer(id, yes) }
        }
        item {
            AnimatedVisibility(
                visible = chat.busy,
                enter = fadeIn(tween(300)),
                exit = fadeOut(tween(200)),
            ) { Thinking() }
        }
    }

    LaunchedEffect(items.size, items.lastOrNull()?.text, chat.busy) {
        val n = list.layoutInfo.totalItemsCount
        if (n > 0) list.animateScrollToItem(n - 1)
    }
}

@Composable
private fun BubbleRow(
    bubble: Chat.Bubble,
    answer: (String, Boolean) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (bubble.mine) Alignment.End else Alignment.Start,
    ) {
        // Both sides are plain text. The user's is coloured and right-aligned; nothing is
        // boxed, so the transcript reads as one column of writing.
        Revealing(
            text = bubble.text,
            reveal = bubble.reveal,
            color = if (bubble.mine) MaterialTheme.colorScheme.primary else Color.Unspecified,
            createdAt = bubble.createdAt,
            modifier = if (bubble.mine) Modifier.fillMaxWidth(0.85f) else Modifier,
            align = if (bubble.mine) TextAlign.End else null,
        )

        val id = bubble.confirmId
        if (bubble.answerable && id != null) {
            Row(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { answer(id, true) }) { Text("Yes") }
                TextButton(onClick = { answer(id, false) }) { Text("No") }
            }
        }
    }
}

/**
 * Letters fade in where they will stay.
 *
 * The clock is real time, not a character counter: each letter starts after its own
 * small stagger and takes ~150 ms to reach full opacity, so the visible edge is a
 * travelling gradient about a dozen letters wide rather than a hard cut.
 *
 * Only the fading window gets per-character spans. Before it, one span; after it, one
 * transparent span holding the layout so nothing reflows as letters arrive.
 */
@Composable
private fun Revealing(
    text: String,
    reveal: Boolean,
    color: Color,
    createdAt: Long,
    modifier: Modifier = Modifier,
    align: TextAlign? = null,
) {
    if (!reveal) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color, modifier = modifier, textAlign = align)
        return
    }

    // Milliseconds since epoch do not fit in an Int; that truncation is what made every
    // letter sit at alpha 0 and the chat look dead.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            withFrameMillis { }
        }
    }
    // Measured from the bubble's birth, not from this composition: a rebuild mid-reveal
    // then resumes, and anything older than the animation is simply finished.
    // `now` ticks every frame so this recomposes; the elapsed value comes from the
    // bubble itself, which is what makes a rebuild resume instead of replay.
    val elapsed = (now.toLong() - createdAt).coerceAtLeast(0L)

    val body = color.takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.onSurface
    val annotated =
        remember(elapsed, text, body) {
            buildAnnotatedString {
                val stagger = Reveal.stagger(text.length)
                val full = Reveal.visible(elapsed, text.length)
                append(text.substring(0, full))
                for (i in full until text.length) {
                    val alpha = Reveal.alpha(elapsed, i, text.length)
                    if (alpha <= 0f) {
                        withStyle(SpanStyle(color = body.copy(alpha = 0f))) {
                            append(text.substring(i))
                        }
                        return@buildAnnotatedString
                    }
                    withStyle(SpanStyle(color = body.copy(alpha = body.alpha * alpha))) {
                        append(text[i])
                    }
                }
            }
        }

    Text(annotated, style = MaterialTheme.typography.bodyLarge, color = body, modifier = modifier, textAlign = align)
}

/**
 * One schedule for both sides of the movement: how long before the next letter starts,
 * and how long each takes to become fully opaque (or fully gone, in the field).
 * Long messages tighten the stagger so the whole thing still finishes in about a second.
 */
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

/** Shown while the runtime unpacks. Same three dots — no progress bar, no file names. */
@Composable
fun Preparing() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val fade by animateFloatAsState(if (visible) 1f else 0f, tween(400), label = "splash")

    Scaffold { inset ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .alpha(fade),
            contentAlignment = Alignment.Center,
        ) { Thinking() }
    }
}

/** The only sign of activity: three dots. Never a command, never a progress bar. */
@Composable
private fun Thinking() {
    val transition = rememberInfiniteTransition(label = "thinking")
    val a by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha",
    )
    Text(
        "• • •",
        modifier = Modifier.alpha(a),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Composer(
    chat: Chat,
    enterToSend: Boolean,
    onMenu: () -> Unit,
) {
    val ghost = chat.ghost
    val keyboard = LocalSoftwareKeyboardController.current

    // The container animates its own height with the content anchored bottom; the field
    // inside is measured unbounded and aligned bottom, so it draws to its natural size
    // instead of being clipped by the animating bounds. That was the jump and the
    // clipped first line. Typing never animates: only a finished departure does.
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 18.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            FilledTonalIconButton(
                onClick = onMenu,
                modifier = Modifier.size(BUTTON_HEIGHT),
                shape = MaterialTheme.shapes.large,
            ) { Icon(Icons.Filled.Menu, contentDescription = "Chats") }

            Spacer(Modifier.width(8.dp))

            OutlinedTextField(
                value = ghost ?: chat.draft,
                onValueChange = { if (ghost == null) chat.draft = it },
                modifier =
                    Modifier
                        .weight(1f)
                        .height(FIELD_ROWS),
                placeholder = { Text("Ask") },
                shape = MaterialTheme.shapes.large,
                maxLines = 3,
                enabled = chat.usable,
                visualTransformation =
                    if (ghost == null) {
                        VisualTransformation.None
                    } else {
                        Departing(
                            elapsed = chat.ghostElapsed,
                            stagger = Reveal.stagger(ghost.length),
                            base = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                keyboardOptions =
                    KeyboardOptions(imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default),
                keyboardActions =
                    KeyboardActions(
                        onSend = {
                            chat.send()
                            keyboard?.hide()
                        },
                    ),
            )

            Spacer(Modifier.width(8.dp))

            FilledIconButton(
                onClick = {
                    chat.send()
                    keyboard?.hide()
                },
                enabled = chat.usable && chat.draft.isNotBlank() && !chat.busy,
                modifier = Modifier.size(BUTTON_HEIGHT),
                shape = MaterialTheme.shapes.large,
            ) { Icon(Icons.Filled.Send, contentDescription = "Send") }
        }
    }
}

/**
 * Fades each letter out in place while the message is being handed to the transcript.
 * The string is unchanged, so the line never reflows and no letter moves; only opacity
 * travels. The colour has to be supplied from the composable because a transformation
 * has no access to the theme.
 */
private class Departing(
    private val elapsed: Int,
    private val stagger: Int,
    private val base: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val faded =
            buildAnnotatedString {
                text.text.forEachIndexed { i, c ->
                    val gone = ((elapsed - i * stagger).toFloat() / Reveal.FADE_MS).coerceIn(0f, 1f)
                    withStyle(SpanStyle(color = base.copy(alpha = base.alpha * (1f - gone)))) {
                        append(c)
                    }
                }
            }
        return TransformedText(faded, OffsetMapping.Identity)
    }
}
