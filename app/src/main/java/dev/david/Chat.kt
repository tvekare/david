package dev.david

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transcript state. Deliberately the only state the UI has: bubbles, a draft, and
 * whether it is thinking. No tool list, no activity log, no status.
 */
class Chat(
    private val agent: Agent?,
    private val scope: CoroutineScope,
    private val onEnd: () -> Unit = {},
    private val onSettled: () -> Unit = {},
    private val onBusy: (Boolean) -> Unit = {},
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
        val reveal: Boolean = true,
    ) {
        val id: Long = nextId++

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

    init {
        if (agent != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    agent.events().collect { e -> withContext(Dispatchers.Main) { on(e) } }
                } finally {
                    withContext(Dispatchers.Main) {
                        current = null
                        markBusy(false)
                        // The engine can be killed while the app is in the background
                        // (Android reaps an app's children once it is cached). The host
                        // decides what to do about that.
                        onEnd()
                    }
                }
            }
        }
    }

    fun newChat() {
        sessionKey = "new-${System.nanoTime()}"
        bubbles.clear()
        current = null
        markBusy(false)
        agent?.newSession()
    }

    /** Switch the engine to another session, then rebuild the transcript from it. */
    fun open(path: String) {
        val a = agent ?: return
        scope.launch {
            val turns =
                withContext(Dispatchers.IO) {
                    val response = a.switchSession(path)
                    if (!response.optBoolean("success", true)) {
                        return@withContext null
                    }
                    runCatching { a.history() }.getOrElse { emptyList() }
                }
            withContext(Dispatchers.Main) {
                if (turns == null) {
                    // Say so instead of silently clearing the screen.
                    bubbles += Bubble(mine = false, "I couldn't open that chat.")
                    return@withContext
                }
                bubbles.clear()
                current = null
                markBusy(false)
                turns.forEach { bubbles += Bubble(mine = !it.user, it.text, reveal = false) }
            }
        }
    }

    /** Bumped when a message is sent, so the field can dim as its letters leave. */
    var sendPulse by mutableIntStateOf(0)

    fun send() {
        val a = agent ?: return
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        bubbles += Bubble(mine = true, text)
        current = null
        markBusy(true)
        sendPulse += 1
        a.prompt(text)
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
                val b =
                    current ?: Bubble(mine = false, "").also {
                        current = it
                        bubbles += it
                    }
                b.text += e.text
            }
            Event.Settled -> {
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

@Composable
fun ChatScreen(
    chat: Chat,
    enterToSend: Boolean,
    onMenu: () -> Unit,
) {
    Scaffold { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .imePadding(),
        ) {
            Crossfade(
                targetState = chat.sessionKey,
                animationSpec = tween(220),
                label = "transcript",
                modifier = Modifier.weight(1f),
            ) { key ->
                Transcript(chat, key)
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
    val list = rememberLazyListState()

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(chat.bubbles, key = { it.id }) { bubble ->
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

    LaunchedEffect(sessionKey, chat.bubbles.size, chat.bubbles.lastOrNull()?.text, chat.busy) {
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
) {
    if (!reveal) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
        return
    }

    var elapsed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            elapsed = (withFrameMillis { it } - start).toInt()
            if (elapsed > MAX_MS) break
        }
    }

    val body = color.takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.onSurface
    val annotated =
        remember(elapsed, text, body) {
            buildAnnotatedString {
                val full = ((elapsed - FADE_MS) / STAGGER_MS).coerceIn(0, text.length)
                append(text.substring(0, full))
                for (i in full until text.length) {
                    val alpha = ((elapsed - i * STAGGER_MS).toFloat() / FADE_MS).coerceIn(0f, 1f)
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

    Text(annotated, style = MaterialTheme.typography.bodyLarge, color = body)
}

/** Stagger between letters, and how long each takes to become fully opaque. */
private const val STAGGER_MS = 9
private const val FADE_MS = 160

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
    val departure = remember { Animatable(1f) }
    LaunchedEffect(chat.sendPulse) {
        if (chat.sendPulse == 0) return@LaunchedEffect
        departure.snapTo(0.05f)
        departure.animateTo(1f, tween(220))
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        FilledTonalIconButton(
            onClick = onMenu,
            modifier = Modifier.size(FIELD_HEIGHT),
            shape = MaterialTheme.shapes.large,
        ) { Icon(Icons.Filled.Menu, contentDescription = "Chats") }

        Spacer(Modifier.width(8.dp))

        OutlinedTextField(
            value = chat.draft,
            onValueChange = { chat.draft = it },
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = FIELD_HEIGHT)
                    .alpha(departure.value),
            placeholder = { Text("Ask") },
            shape = MaterialTheme.shapes.large,
            maxLines = 4,
            enabled = chat.usable,
            // The return key sends unless the user turned that off in settings.
            keyboardOptions =
                KeyboardOptions(imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default),
            keyboardActions = KeyboardActions(onSend = { chat.send() }),
        )

        Spacer(Modifier.width(8.dp))

        FilledIconButton(
            onClick = { chat.send() },
            enabled = chat.usable && chat.draft.isNotBlank() && !chat.busy,
            modifier = Modifier.size(FIELD_HEIGHT),
            shape = MaterialTheme.shapes.large,
        ) { Icon(Icons.Filled.Send, contentDescription = "Send") }
    }
}
