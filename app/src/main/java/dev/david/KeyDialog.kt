package dev.david

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A key first, then the models that key can actually reach, so nobody has to type a model
 * id from memory. Long names are kept on one line and ellipsised rather than pushing the
 * dropdown wider than the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyDialog(
    onDismiss: () -> Unit,
    savedKey: String? = null,
    savedModel: String? = null,
    savedMedia: MediaSelection = MediaSelection(),
    onSave: (String, String, MediaSelection) -> Unit,
    fetchModels: suspend (String) -> Result<List<Models.Item>>,
) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<Models.Item>>(emptyList()) }
    var chosen by remember { mutableStateOf<Models.Item?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf(savedMedia.image) }
    var audio by remember { mutableStateOf(savedMedia.audio) }
    var music by remember { mutableStateOf(savedMedia.music) }
    var video by remember { mutableStateOf(savedMedia.video) }
    val openRouter = key.trim().startsWith("sk-or-v1-")

    // A key that is already stored should say so, and offer its models without retyping.
    LaunchedEffect(savedKey) {
        if (savedKey == null || key.isNotEmpty()) return@LaunchedEffect
        key = savedKey
        loading = true
        scope.launch {
            fetchModels(savedKey)
                .onSuccess { list ->
                    models = list
                    chosen = list.firstOrNull { it.id == savedModel } ?: list.firstOrNull()
                }.onFailure { error = it.message }
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Paste a key. OpenRouter keys can also make images, audio and video.")
                OutlinedTextField(
                    value = key,
                    onValueChange = {
                        key = it
                        chosen = null
                        models = emptyList()
                        error = null
                    },
                    label = { Text("key") },
                    singleLine = true,
                )

                TextButton(
                    enabled = key.isNotBlank() && !loading,
                    onClick = {
                        loading = true
                        error = null
                        scope.launch {
                            fetchModels(key.trim())
                                .onSuccess { list ->
                                    models = list
                                    chosen = list.firstOrNull()
                                    if (list.isEmpty()) error = "That key did not list any models."
                                }.onFailure { error = it.message ?: "Could not reach the provider." }
                            loading = false
                        }
                    },
                ) { Text(if (loading) "Looking for models..." else "Find models") }

                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                if (openRouter) {
                    Text("Media models", style = MaterialTheme.typography.labelLarge)
                    MediaField("images", image, { image = it })
                    MediaField("speech", audio, { audio = it })
                    MediaField("music", music, { music = it })
                    MediaField("video", video, { video = it })
                }

                if (models.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                        OutlinedTextField(
                            value = chosen?.name.orEmpty(),
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("model") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            models.forEach { item ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            item.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    onClick = {
                                        chosen = item
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        chosen?.id.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = chosen != null,
                onClick = {
                    chosen?.let {
                        onSave(
                            key.trim(),
                            it.id,
                            MediaSelection(image, audio, music, video),
                        )
                    }
                },
            ) { Text("Use this") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MediaField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
