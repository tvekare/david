package dev.david

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    root: File,
    enterToSend: Boolean,
    onEnterToSend: (Boolean) -> Unit,
    skills: List<Skills.Item>,
    onSkills: () -> Unit,
    onOpenSkill: (Skills.Item) -> Unit,
    onFolders: () -> Unit,
    onConfirmUndo: () -> Unit,
    onKey: () -> Unit,
    savedKey: String? = null,
    notifyFinished: Boolean,
    onNotifyFinished: (Boolean) -> Unit,
    selectMenu: Boolean,
    onSelectMenu: (Boolean) -> Unit,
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
                Text(
                    "API key and model",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onFolders,
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Folders it can see", style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onConfirmUndo,
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Clear undo cache", style = MaterialTheme.typography.bodyLarge)
            }
            SettingRow("Notify me when done") {
                Switch(checked = notifyFinished, onCheckedChange = onNotifyFinished)
            }
            SettingRow("Show david when I select text") {
                Switch(checked = selectMenu, onCheckedChange = onSelectMenu)
            }
            SettingRow("Send when I press enter") {
                Switch(checked = enterToSend, onCheckedChange = onEnterToSend)
            }
            // Not a setting: what this build actually ships, so nobody has to guess how old
            // the toolkit is. The file is written by tools/fetch-runtime.sh.
            val runtime by produceState<String?>(null, root) {
                value =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val lines = File(root, "usr/versions.txt").readLines()
                            val version = { name: String ->
                                lines.firstOrNull { it.startsWith("$name ") }?.substringAfter(' ')
                            }
                            val date =
                                lines.firstOrNull()?.substringAfter("fetched ")?.substringBefore('T')
                            listOfNotNull(
                                version("nodejs")?.let { "Node $it" },
                                version("python")?.let { "Python $it" },
                                date?.let { "fetched $it" },
                            ).joinToString(", ")
                        }.getOrNull()
                    }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Runtime", style = MaterialTheme.typography.bodyLarge)
                runtime?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            var skillsOpen by remember { mutableStateOf(false) }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { skillsOpen = !skillsOpen },
                    ).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Skills", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (skillsOpen) "hide" else "show",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (skillsOpen) {
                if (skills.isEmpty()) {
                    Text(
                        "Nothing here yet. Ask david for a job you keep repeating and it writes one.",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    skills.forEach { skill ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onOpenSkill(skill) },
                                ).padding(start = 32.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                        ) {
                            Text(skill.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                skill.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onSkills,
                    modifier = Modifier.padding(start = 20.dp),
                ) { Text("Add one") }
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
                        "david can write one down as a skill and reuse it. You can also add " +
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
