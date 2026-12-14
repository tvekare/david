package dev.david

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The drawer holds conversations, not abstractions: chats, then Settings at the bottom.
 * Settings is one flat page; anything that needs a list of its own (skills) gets a page.
 */
@Composable
fun App(
    chat: Chat,
    sessions: List<Sessions.Item>,
    enterToSend: Boolean,
    onEnterToSend: (Boolean) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                ) {
                    NavigationDrawerItem(
                        label = { Text("New chat") },
                        selected = false,
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        onClick = {
                            chat.newChat()
                            scope.launch { drawer.close() }
                        },
                    )

                    HorizontalDivider(Modifier.padding(vertical = 4.dp))

                    Column(Modifier.weight(1f)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            sessions.forEach { session ->
                                NavigationDrawerItem(
                                    label = {
                                        Text(
                                            session.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    selected = false,
                                    onClick = {
                                        chat.open(session.file.path)
                                        scope.launch { drawer.close() }
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider()
                    NavigationDrawerItem(
                        label = { Text("Settings") },
                        selected = false,
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        onClick = {
                            settings = true
                            scope.launch { drawer.close() }
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
    ) {
        if (settings) {
            SettingsScreen(enterToSend, onEnterToSend) { settings = false }
        } else {
            ChatScreen(chat, enterToSend) { scope.launch { drawer.open() } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    enterToSend: Boolean,
    onEnterToSend: (Boolean) -> Unit,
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
            SettingRow("Send when I press enter") {
                Switch(checked = enterToSend, onCheckedChange = onEnterToSend)
            }
        }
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
