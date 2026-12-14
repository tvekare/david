package dev.david
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The drawer holds conversations, not abstractions: chats, then Settings at the bottom.
 * Settings is one flat page; skills get their own page because a list is read, not set.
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
    onClearUndo: () -> Unit,
    onSaveKey: (String, String) -> Unit,
    notifyFinished: Boolean,
    onNotifyFinished: (Boolean) -> Unit,
    notifySound: Boolean,
    onNotifySound: (Boolean) -> Unit,
    runnerBusy: (String) -> Boolean = { false },
    alpha: Float = 1f,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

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

    var settings by remember { mutableStateOf(false) }
    var skillList by remember { mutableStateOf(false) }
    var openSkill by remember { mutableStateOf<Skills.Item?>(null) }
    var doomed by remember { mutableStateOf<Sessions.Item?>(null) }
    var keyDialog by remember { mutableStateOf(false) }

    // Back walks out one screen at a time and only then leaves the app.
    BackHandler(enabled = openSkill != null) { openSkill = null }
    BackHandler(enabled = openSkill == null && skillList) { skillList = false }
    BackHandler(enabled = openSkill == null && !skillList && settings) { settings = false }
    // At the root, back opens the chat list instead of leaving the app.
    BackHandler(enabled = openSkill == null && !skillList && !settings) {
        scope.launch { drawer.open() }
    }

    val depth =
        when {
            openSkill != null -> 3
            skillList -> 2
            settings -> 1
            else -> 0
        }

    ModalNavigationDrawer(
        drawerState = drawer,
        // Behind the screens: no edge swipe once you are inside settings.
        gesturesEnabled = depth == 0,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                ) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(sessions, key = { it.file.path }) { session ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .combinedClickable(
                                        indication = null,
                                        interactionSource = remember { MutableInteractionSource() },
                                        onClick = {
                                            chat.open(session.file.path)
                                            scope.launch { drawer.close() }
                                        },
                                        onLongClick = { doomed = session },
                                    ),
                            ) {
                                Text(
                                    session.title,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                // Close first, then switch: the pane must not slide while the
                                // screen behind it fades.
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
        // Chat <-> settings crossfades; settings submenus slide in the direction you moved.
        val depth =
            when {
                openSkill != null -> 3
                skillList -> 2
                settings -> 1
                else -> 0
            }
        AnimatedContent(
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
            targetState = depth,
            transitionSpec = {
                if (initialState == 0 || targetState == 0) {
                    fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(140))
                } else if (targetState > initialState) {
                    slideInHorizontally(tween(220)) { it / 3 } togetherWith
                        slideOutHorizontally(tween(220)) { -it / 4 }
                } else {
                    slideInHorizontally(tween(220)) { -it / 3 } togetherWith
                        slideOutHorizontally(tween(220)) { it / 4 }
                }
            },
            label = "screens",
        ) { level ->
            when (level) {
                3 ->
                    openSkill?.let { skill ->
                        SkillScreen(skill) { openSkill = null }
                    }
                2 ->
                    SkillsScreen(
                        skills = skills,
                        note = importNote,
                        onOpen = { openSkill = it },
                        onImport = { importing = true },
                        onBack = { skillList = false },
                    )
                1 ->
                    SettingsScreen(
                        enterToSend = enterToSend,
                        onEnterToSend = onEnterToSend,
                        onSkills = { skillList = true },
                        onClearUndo = onClearUndo,
                        onKey = { keyDialog = true },
                        notifyFinished = notifyFinished,
                        onNotifyFinished = onNotifyFinished,
                        notifySound = notifySound,
                        onNotifySound = onNotifySound,
                        onBack = { settings = false },
                    )
                else ->
                    ChatScreen(chat, enterToSend, onMenu = { scope.launch { drawer.open() } }, alpha = alpha)
            }
        }
    }

    if (keyDialog) {
        KeyDialog(
            onDismiss = { keyDialog = false },
            onSave = { key, model ->
                keyDialog = false
                onSaveKey(key, model)
            },
        )
    }

    doomed?.let { session ->
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text("Delete this chat?") },
            text = { Text("The conversation will be gone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        session.file.delete()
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
                    "A skill is instructions written by someone else, and david will follow " +
                        "them: only add one you trust. Ask david for a job you will want repeated, " +
                        "and it writes the skill.",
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
            dismissButton = {
                TextButton(onClick = { importing = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    enterToSend: Boolean,
    onEnterToSend: (Boolean) -> Unit,
    onSkills: () -> Unit,
    onClearUndo: () -> Unit,
    onKey: () -> Unit,
    notifyFinished: Boolean,
    onNotifyFinished: (Boolean) -> Unit,
    notifySound: Boolean,
    onNotifySound: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onKey,
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("API key and model", style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClearUndo,
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Clear undo cache", style = MaterialTheme.typography.bodyLarge)
            }
            SettingRow("Tell me when a background answer is ready") {
                Switch(checked = notifyFinished, onCheckedChange = onNotifyFinished)
            }
            SettingRow("Also make a sound") {
                Switch(
                    checked = notifySound,
                    onCheckedChange = onNotifySound,
                    enabled = notifyFinished,
                )
            }
            SettingRow("Send when I press enter") {
                Switch(checked = enterToSend, onCheckedChange = onEnterToSend)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onSkills,
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Skills", style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(
    skills: List<Skills.Item>,
    note: String?,
    onOpen: (Skills.Item) -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Skills") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onImport) { Text("Add") }
                },
            )
        },
    ) { inset ->
        if (note != null) {
            Text(
                note,
                modifier = Modifier.padding(inset).padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (skills.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(inset)
                    .padding(24.dp),
            ) {
                Text(
                    "Nothing here yet.   When you keep asking for the same kind of job, " +
                        "David can write one down as a skill and reuse it. You can also add " +
                        "one you were given, with Add.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(inset)
                    .verticalScroll(rememberScrollState()),
            ) {
                skills.forEach { skill ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(skill) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(skill.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            skill.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Read-only on purpose: editing a skill is the agent's job, not a settings screen's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillScreen(
    skill: Skills.Item,
    onBack: () -> Unit,
) {
    val text =
        remember(skill) {
            runCatching { Skills.body(skill.file.readText()) }.getOrDefault("")
        }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(skill.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) { MarkdownText(text) }
    }
}

@Composable
private fun SettingRow(
    label: String,
    control: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        control()
    }
}

/** Two fields, because a key alone does not say which model to ask for. */
@Composable
private fun KeyDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Paste your key. OpenRouter keys can also generate images, video and audio.")
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("key") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("model, e.g. anthropic/claude-sonnet-4.5") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = key.isNotBlank() && model.isNotBlank(),
                onClick = { onSave(key.trim(), model.trim()) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
