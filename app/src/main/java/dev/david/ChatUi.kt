package dev.david

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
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
) {
    Scaffold { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .imePadding(),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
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
    // Switching is instant: the transcript belongs to its chat and is replaced with it.
    BubbleList(chat, chat.bubbles)
}

@Composable
private fun BubbleList(
    chat: Chat,
    items: List<Chat.Bubble>,
    modifier: Modifier = Modifier,
) {
    // Bottom-anchored: with reverseLayout the newest message is item 0 at the bottom, so a
    // chat opens already there and never scrolls into place.
    val list = rememberLazyListState()
    var settled by remember(items.firstOrNull()?.id) { mutableStateOf(false) }
    val shown = items.asReversed()

    // One selection registry for the whole transcript: a container per bubble multiplied the
    // selection bookkeeping by the number of messages, which is felt on scroll.
    SelectionContainer {
        LazyColumn(
            state = list,
            reverseLayout = true,
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                AnimatedVisibility(
                    // Nothing appears until the message has finished leaving the field.
                    visible = chat.busy && chat.ghost == null,
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(200)),
                ) { Thinking(chat.status) }
            }
            items(shown, key = { it.id }) { bubble ->
                BubbleRow(bubble, streaming = chat.streaming(bubble)) { id, yes ->
                    chat.answer(id, yes)
                }
            }
        }
    }

    // Keep the last line visible when the keyboard covers the field.
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottom) {
        if (imeBottom > 0) list.scrollToItem(0)
    }
    // The viewport changes after the first pass, so follow it once it has.
    LaunchedEffect(list.layoutInfo.viewportSize) {
        if (imeBottom > 0) list.scrollToItem(0)
    }

    // Only new messages animate once the transcript has settled.
    LaunchedEffect(items.size, items.lastOrNull()?.text, chat.busy) {
        if (list.layoutInfo.totalItemsCount == 0) return@LaunchedEffect
        if (settled) list.animateScrollToItem(0)
        settled = true
    }
}

/**
 * Whether rendering this as markdown would change anything. Prose that happens to wrap is left in
 * the plain reveal, so it never reflows; a list, table, heading, quote, code block or emphasis does
 * get the renderer, because it has structure the plain text cannot show.
 */
private fun looksMarkdown(text: String): Boolean {
    if (Regex("(?m)^```").containsMatchIn(text)) return true
    if (Regex("(?m)^#{1,6}\\s").containsMatchIn(text)) return true
    if (Regex("(?m)^\\s*([-*+]|\\d+\\.)\\s+").containsMatchIn(text)) return true
    if (Regex("(?m)^\\s*>").containsMatchIn(text)) return true
    if (text.contains("**") || text.contains("__")) return true
    if (Regex("\\[[^\\]]+\\]\\([^)]+\\)").containsMatchIn(text)) return true
    if (Regex("(?m)^\\s*\\|[^\\n]*\\|").containsMatchIn(text)) return true
    if (Regex("`[^`\\n]+`").containsMatchIn(text)) return true
    return false
}

@Composable
private fun BubbleRow(
    bubble: Chat.Bubble,
    streaming: Boolean,
    answer: (String, Boolean) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (bubble.mine) Alignment.End else Alignment.Start,
    ) {
        // Both sides are plain text. The user's is coloured and right-aligned; nothing is
        // boxed, so the transcript reads as one column of writing.
        if (!bubble.mine && bubble.markdown && looksMarkdown(bubble.text)) {
            // Settled answers are markdown: the agent writes lists, bold and code, and showing
            // the asterisks is the difference between finished and raw.
            MarkdownText(
                text = bubble.text,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            Revealing(
                text = bubble.text,
                reveal = bubble.reveal,
                color = if (bubble.mine) MaterialTheme.colorScheme.primary else Color.Unspecified,
                createdAt = bubble.createdAt,
                modifier = if (bubble.mine) Modifier.fillMaxWidth(0.85f) else Modifier,
                align = if (bubble.mine) TextAlign.End else null,
            )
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
    // Tick only while this text is still arriving. A ticker that never stops means every
    // bubble in the transcript recomposes 60 times a second, which is felt as lag when
    // scrolling.
    LaunchedEffect(text.length) {
        val end = createdAt + Reveal.total(text.length)
        while (System.currentTimeMillis() < end) {
            now = System.currentTimeMillis()
            withFrameMillis { }
        }
        now = System.currentTimeMillis()
    }
    // Measured from the bubble's birth, not from this composition: a rebuild mid-reveal
    // then resumes, and anything older than the animation is simply finished.
    // `now` ticks every frame so this recomposes; the elapsed value comes from the
    // bubble itself, which is what makes a rebuild resume instead of replay.
    val elapsed = (now.toLong() - createdAt).coerceAtLeast(0L)

    // Settled text is plain text: no spans, no work on scroll.
    if (elapsed >= Reveal.total(text.length)) {
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = color, modifier = modifier, textAlign = align)
        }
        return
    }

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

    // Selectable, and the selection survives the reveal because the AnnotatedString keeps the same
    // character offsets as it settles: letters appear in place rather than shifting.
    Text(annotated, style = MaterialTheme.typography.bodyLarge, color = body, modifier = modifier, textAlign = align)
}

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
private fun Thinking(word: String? = null) {
    val transition = rememberInfiniteTransition(label = "thinking")
    val a by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha",
    )
    Text(
        if (word == null) "• • •" else "• • • $word",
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

            // Send becomes stop while a run is going, and back again when it settles.
            Crossfade(
                targetState = chat.busy,
                animationSpec = tween(180),
                label = "composer-action",
            ) { busy ->
                if (busy) {
                    FilledIconButton(
                        onClick = { chat.stop() },
                        modifier = Modifier.size(BUTTON_HEIGHT),
                        shape = MaterialTheme.shapes.large,
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                    ) { Icon(Icons.Filled.Close, contentDescription = "Stop") }
                } else {
                    FilledIconButton(
                        onClick = {
                            chat.send()
                            keyboard?.hide()
                        },
                        enabled = chat.usable && chat.draft.isNotBlank(),
                        modifier = Modifier.size(BUTTON_HEIGHT),
                        shape = MaterialTheme.shapes.large,
                    ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
                }
            }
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
