package dev.david

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Two setup screens. They speak in the user's words: no paths, no permission names,
 * no "MANAGE_EXTERNAL_STORAGE". One decision each.
 */

@Composable
fun AskForFiles(onOpen: () -> Unit) {
    Scaffold { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            Text("Let david see your files", style = MaterialTheme.typography.headlineSmall)
            Text(
                "To tidy, rename or convert anything, david needs to read and change the files " +
                    "on this phone. The next screen asks for that. You choose the folders afterwards.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChooseFolders(
    folders: List<String>,
    chosen: Set<String>,
    onToggle: (String) -> Unit,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = { Text("Folders it can see") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            }
        },
    ) { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .padding(horizontal = 16.dp),
        ) {
            Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Which folders can david use?", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "It can't see anything you leave unticked. You can change this later.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            LazyColumn(Modifier.weight(1f)) {
                items(folders) { path ->
                    val on = chosen.contains(path)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(path) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = { onToggle(path) })
                        Text(Roots.nameOf(path), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            Button(
                onClick = onDone,
                enabled = chosen.isNotEmpty(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
            ) { Text(if (chosen.isEmpty()) "Pick at least one" else "done") }
        }
    }
}
