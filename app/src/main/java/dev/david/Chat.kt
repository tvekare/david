package dev.david

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
) {
    class Bubble(
        val mine: Boolean,
        initial: String,
        val confirmId: String? = null,
    ) {
        var text by mutableStateOf(initial)
        var answerable by mutableStateOf(confirmId != null)
    }

    val bubbles = mutableStateListOf<Bubble>()
    var draft by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set

    val usable: Boolean get() = agent != null

    private var current: Bubble? = null

    init {
        if (agent != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    agent.events().collect { e -> withContext(Dispatchers.Main) { on(e) } }
                } finally {
                    withContext(Dispatchers.Main) {
                        current = null
                        busy = false
                        // The engine can be killed while the app is in the background
                        // (Android reaps an app's children once it is cached). The host
                        // decides what to do about that.
                        onEnd()
                    }
                }
            }
        }
    }

    fun send() {
        val a = agent ?: return
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        bubbles += Bubble(mine = true, text)
        current = null
        busy = true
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
                busy = false
            }
            is Event.Failed -> {
                current = null
                busy = false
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
        /** Used when the runtime or credentials are missing: says so, takes no input. */
        fun stub(
            notice: String,
            scope: CoroutineScope,
        ) = Chat(null, scope).apply { bubbles += Bubble(mine = false, notice) }
    }
}

@Composable
fun ChatScreen(chat: Chat) {
    Scaffold { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .imePadding(),
        ) {
            val list = rememberLazyListState()

            LazyColumn(
                state = list,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(chat.bubbles.size) { i ->
                    BubbleRow(chat.bubbles[i]) { id, yes -> chat.answer(id, yes) }
                }
                if (chat.busy) item { Thinking() }
            }

            LaunchedEffect(chat.bubbles.size, chat.bubbles.lastOrNull()?.text, chat.busy) {
                val n = list.layoutInfo.totalItemsCount
                if (n > 0) list.animateScrollToItem(n - 1)
            }

            Composer(chat)
        }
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
        if (bubble.mine) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.large,
            ) {
                Text(bubble.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        } else {
            Text(bubble.text, style = MaterialTheme.typography.bodyLarge)
        }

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

/** Shown while the runtime unpacks. Same three dots — no progress bar, no file names. */
@Composable
fun Preparing() {
    Scaffold { inset ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(inset),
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
private fun Composer(chat: Chat) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        OutlinedTextField(
            value = chat.draft,
            onValueChange = { chat.draft = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Ask") },
            shape = MaterialTheme.shapes.extraLarge,
            maxLines = 6,
            enabled = chat.usable,
        )
        Spacer(Modifier.width(8.dp))
        FilledIconButton(
            onClick = { chat.send() },
            enabled = chat.usable && chat.draft.isNotBlank() && !chat.busy,
            modifier = Modifier.padding(bottom = 4.dp),
        ) { Text("↑") }
    }
}
