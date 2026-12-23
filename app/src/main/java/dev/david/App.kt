package dev.david

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The drawer holds conversations, and Settings holds everything else. Two levels only:
 * Settings is one page, and reading a skill is the single thing that opens separately.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App(
    chat: Chat,
    sessions: List<Sessions.Item>,
    skills: List<Skills.Item>,
    root: File,
    enterToSend: Boolean,
    onEnterToSend: (Boolean) -> Unit,
    onSkillsChanged: () -> Unit,
    onConfirmUndo: () -> Unit,
    savedKey: String? = null,
    savedModel: String? = null,
    savedMedia: MediaSelection = MediaSelection(),
    folders: List<String> = emptyList(),
    chosenFolders: Set<String> = emptySet(),
    foldersOpen: Boolean = false,
    onToggleFolder: (String) -> Unit = {},
    onApplyFolders: () -> Unit = {},
    onDismissFolders: () -> Unit = {},
    onFolders: () -> Unit = {},
    onSaveKey: (String, String, MediaSelection) -> Unit = { _, _, _ -> },
    fetchModels: suspend (String) -> Result<List<Models.Item>> = { Result.success(emptyList()) },
    notifyFinished: Boolean = false,
    onNotifyFinished: (Boolean) -> Unit = {},
    busySessions: Set<String> = emptySet(),
    unreadSessions: Set<String> = emptySet(),
) {
    // Not saved across launches: a drawer left open when the app died would otherwise
    // reopen over the conversation it was covering.
    val drawer = remember { DrawerState(DrawerValue.Closed) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var settings by remember { mutableStateOf(false) }
    var openSkill by remember { mutableStateOf<Skills.Item?>(null) }
    var doomed by remember { mutableStateOf<Sessions.Item?>(null) }
    var keyDialog by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importNote by remember { mutableStateOf<String?>(null) }

    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                importNote =
                    runCatching {
                        val name = withContext(Dispatchers.IO) { Skills.install(context, root, uri) }
                        onSkillsChanged()
                        "Added $name."
                    }.getOrElse { "Couldn't add it: ${it.message}" }
            }
        }

    // The comparison that has been failing: these keys against the row paths below.
    LaunchedEffect(busySessions, unreadSessions) {
        if (busySessions.isNotEmpty() || unreadSessions.isNotEmpty()) {
            android.util.Log.i(
                "david",
                "marks busy=${busySessions.map { it.substringAfterLast('/') }} unread=${unreadSessions.map { it.substringAfterLast('/') }}",
            )
        }
    }

    val depth =
        when {
            openSkill != null -> 2
            settings -> 1
            else -> 0
        }

    // Back walks out one level and then opens the chat list, rather than leaving.
    BackHandler(enabled = openSkill != null) { openSkill = null }
    BackHandler(enabled = openSkill == null && settings) { settings = false }
    BackHandler(enabled = openSkill == null && !settings) {
        scope.launch { drawer.snapTo(DrawerValue.Open) }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = depth == 0,
        drawerContent = {
            // The panel is positioned at once so rows are where the finger lands, and slides
            // visually over it: an animated hit area is what used to swallow the first tap.
            // Same duration and curve the drawer itself uses, so the panel and its contents move as
            // one thing instead of two.
            val slide by animateFloatAsState(
                if (drawer.isOpen) 0f else -1f,
                tween(250, easing = FastOutSlowInEasing),
                label = "drawer",
            )
            ModalDrawerSheet {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .graphicsLayer { translationX = slide * size.width }
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                ) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(sessions, key = { it.file.path }) { session ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    // Ripple and a real touch height: a tap with no feedback is
                                    // indistinguishable from a swallowed one.
                                    .heightIn(min = 48.dp)
                                    // While the sheet is still sliding, a tap is cancelled
                                    // before release, so the first tap of every other switch
                                    // was lost. Press opens immediately in that window; once the
                                    // drawer is settled, tap and long-press behave normally.
                                    .then(
                                        if (drawer.isOpen) {
                                            Modifier.combinedClickable(
                                                onClick = {
                                                    chat.open(session.file.path)
                                                    scope.launch { drawer.close() }
                                                },
                                                onLongClick = { doomed = session },
                                            )
                                        } else {
                                            Modifier.pointerInput(session.file.path) {
                                                awaitEachGesture {
                                                    awaitFirstDown(requireUnconsumed = false)
                                                    chat.open(session.file.path)
                                                    scope.launch { drawer.close() }
                                                }
                                            }
                                        },
                                    ),
                            ) {
                                SessionTitle(
                                    title = session.title,
                                    busy = busySessions.contains(session.file.path),
                                    unread = unreadSessions.contains(session.file.path),
                                    current = session.file.path == chat.sessionKey,
                                )
                            }
                        }
                    }

                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NavigationDrawerItem(
                            label = { Text("New chat") },
                            selected = false,
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            onClick = {
                                chat.newChat()
                                scope.launch { drawer.close() }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                scope.launch {
                                    drawer.close()
                                    settings = true
                                }
                            },
                        ) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                    }
                }
            }
        },
    ) {
        AnimatedContent(
            modifier =
                Modifier
                    .background(MaterialTheme.colorScheme.background),
            targetState = depth,
            transitionSpec = {
                if (initialState == 0 || targetState == 0) {
                    fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                } else if (targetState > initialState) {
                    slideInHorizontally(tween(240)) { it } togetherWith
                        slideOutHorizontally(tween(240)) { -it / 3 }
                } else {
                    slideInHorizontally(tween(240)) { -it / 3 } togetherWith
                        slideOutHorizontally(tween(240)) { it }
                }
            },
            label = "screens",
        ) { level ->
            when (level) {
                2 ->
                    openSkill?.let { skill ->
                        SkillScreen(skill) { openSkill = null }
                    }

                1 ->
                    SettingsScreen(
                        root = root,
                        enterToSend = enterToSend,
                        onEnterToSend = onEnterToSend,
                        skills = skills,
                        onSkills = { importing = true },
                        onOpenSkill = { openSkill = it },
                        onFolders = onFolders,
                        onConfirmUndo = { confirmUndo = true },
                        onKey = { keyDialog = true },
                        savedKey = savedKey,
                        notifyFinished = notifyFinished,
                        onNotifyFinished = onNotifyFinished,
                        onBack = { settings = false },
                    )

                else ->
                    ChatScreen(chat, enterToSend, onMenu = { scope.launch { drawer.snapTo(DrawerValue.Open) } })
            }
        }
    }

    if (foldersOpen) {
        FoldersDialog(folders, chosenFolders, onToggleFolder, onApplyFolders, onDismissFolders)
    }

    if (confirmUndo) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Clear undo cache?") },
            text = { Text("This deletes the copies kept for undoing recent changes.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUndo = false
                        onConfirmUndo()
                    },
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Cancel") } },
        )
    }

    if (keyDialog) {
        KeyDialog(
            onDismiss = { keyDialog = false },
            savedKey = savedKey,
            savedModel = savedModel,
            savedMedia = savedMedia,
            onSave = { key, model, media ->
                keyDialog = false
                onSaveKey(key, model, media)
            },
            fetchModels = fetchModels,
        )
    }

    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text("Delete this chat?") },
            text = { Text("The conversation will be gone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        doomed?.file?.delete()
                        doomed = null
                        onSkillsChanged()
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { doomed = null }) { Text("Cancel") } },
        )
    }

    if (importing) {
        AlertDialog(
            onDismissRequest = { importing = false },
            title = { Text("Add a skill?") },
            text = {
                Text(
                    "A skill is instructions written by someone else, and david will follow them: " +
                        "only add one you trust. Ask david for a job you will want repeated, and it " +
                        "writes the skill.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importing = false
                        picker.launch(arrayOf("text/*", "application/octet-stream"))
                    },
                ) { Text("Choose file") }
            },
            dismissButton = { TextButton(onClick = { importing = false }) { Text("Cancel") } },
        )
    }

    importNote?.let { note ->
        AlertDialog(
            onDismissRequest = { importNote = null },
            text = { Text(note) },
            confirmButton = { TextButton(onClick = { importNote = null }) { Text("Fine") } },
        )
    }
}

/** The same shape as the API key dialog: a list, then Cancel or Apply. No page, no back arrow. */
@Composable
private fun FoldersDialog(
    folders: List<String>,
    chosen: Set<String>,
    onToggle: (String) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folders it can see") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(folders) { path ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onToggle(path) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = chosen.contains(path), onCheckedChange = { onToggle(path) })
                        Text(Roots.nameOf(path), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = onApply) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * One dot, two meanings: pulsing while the chat is working, solid once it finished while you were
 * elsewhere. The chat you are in is tinted, so the list says where you are.
 */
@Composable
private fun SessionTitle(
    title: String,
    busy: Boolean,
    unread: Boolean,
    current: Boolean,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy || unread) {
            val pulse =
                if (busy) {
                    val transition = rememberInfiniteTransition(label = "dot")
                    val a by transition.animateFloat(
                        initialValue = 0.25f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
                        label = "pulse",
                    )
                    a
                } else {
                    1f
                }
            Text(
                "•",
                modifier = Modifier.padding(end = 8.dp).alpha(pulse),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color =
                if (current) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
