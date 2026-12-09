package com.sovereignedge.waypoint.ui.settings

import com.sovereignedge.waypoint.ui.common.bouncyClickable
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
import androidx.compose.material3.Button
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sovereignedge.waypoint.BuildConfig
import com.sovereignedge.waypoint.GuideApp
import com.sovereignedge.waypoint.R
import com.sovereignedge.waypoint.Settings
import com.sovereignedge.waypoint.ai.ClaudeService
import com.sovereignedge.waypoint.ui.common.AppIconButton
import com.sovereignedge.waypoint.ui.common.ConfirmDialog
import com.sovereignedge.waypoint.ui.common.GroupLabel
import com.sovereignedge.waypoint.ui.common.Tile
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: GuideApp, onBack: () -> Unit, onXboxSync: () -> Unit = {}) {
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var keyDraft by rememberSaveable { mutableStateOf("") }
    // Tied to a running test, which does not survive the activity being recreated, so these are not saved.
    var keyStatus by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    var showLicences by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("SETTINGS") }, navigationIcon = { AppIconButton(R.drawable.ic_arrow_back, "Back", onClick = onBack) })
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            GroupLabel("Guide")
            Section {
                Text("Built-in guide, version ${settings.packVersion.coerceAtLeast(0)}", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Missions, things to find and reference pages ship with the app and work offline. Updates to the app refresh them without touching your ticks, your notes or anything you added.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Toggle("Spoiler-free AI", "Asks any AI you use from here not to spoil the story past where you are.", settings.spoilerFree) { app.settings.setSpoilerFree(it) }
            }

            // Only in builds made with an Xbox app registration; otherwise the feature does not exist for the player.
            if (app.xbox.available) {
            GroupLabel("Catch up with the game")
            Section {
                Text("Xbox achievements", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Playing on Xbox? Sign in with Microsoft and the app ticks the story missions your achievements prove you have finished. You review the list first, and nothing from your account is kept.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onXboxSync) { Text("Sync from Xbox") }
            }
            }

            GroupLabel("AI extras (optional)")
            Section {
                Text(
                    "The guide works without any of this. A Claude API key from console.anthropic.com adds a built-in chat and AI drafts for pages the guide doesn't cover. The key is encrypted on this phone and sent only to Anthropic; usage is billed to your account. To use a subscription instead, use the AI button, which needs no key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (settings.hasApiKey) {
                    Text("An API key is saved.", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !testing, onClick = {
                            testing = true
                            keyStatus = "Testing…"
                            scope.launch {
                                keyStatus = runCatching { app.claude.testConnection() }.getOrElse { ClaudeService.describe(it) }
                                testing = false
                            }
                        }) { Text("Test") }
                        TextButton(onClick = { app.settings.clearApiKey(); app.claude.forget(); keyStatus = null }) { Text("Remove key") }
                    }
                } else {
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(enabled = keyDraft.isNotBlank(), onClick = { app.settings.setApiKey(keyDraft); app.claude.forget(); keyDraft = ""; keyStatus = "Key saved." }) { Text("Save key") }
                }
                keyStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            }

            // Model and writing options only matter once a key is in.
            if (settings.hasApiKey) {
                GroupLabel("Model")
                Section {
                    Settings.MODELS.forEach { (id, label) -> Choice(label, settings.model == id) { app.settings.setModel(id) } }
                    Spacer(Modifier.height(8.dp))
                    Text("Effort", style = MaterialTheme.typography.titleMedium)
                    Row { Settings.EFFORTS.forEach { level -> Choice(level.replaceFirstChar { it.uppercase() }, settings.effort == level, Modifier.weight(1f)) { app.settings.setEffort(level) } } }
                }

                GroupLabel("Writing")
                Section {
                    Toggle(
                        "Search the web",
                        "The game is newer than Claude's training data, so leave this on for current facts. Each search is billed by Anthropic on top of the tokens.",
                        settings.webSearch,
                    ) { app.settings.setWebSearch(it) }
                }
            }

            GroupLabel("Appearance")
            Section {
                Row { Settings.THEME_MODES.forEach { (id, label) -> Choice(label, settings.themeMode == id, Modifier.weight(1f)) { app.settings.setThemeMode(id) } } }
            }

            GroupLabel("Data")
            Section {
                Text("Playthroughs, lists, pages, ticks and pins are stored only on this phone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { confirmWipe = true }) { Text("Erase all guide data", color = MaterialTheme.colorScheme.error) }
            }

            GroupLabel("About")
            Section {
                Text("Getaway Guide ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "An unofficial, fan-made companion. Not affiliated with, endorsed by or sponsored by Rockstar Games or Take-Two Interactive. " +
                        "Grand Theft Auto is a trademark of Take-Two Interactive Software, Inc. This app contains no game artwork or files.\n\n" +
                        "The built-in guide was written for this app from public sources and can be wrong or out of date; AI drafts are marked as such. " +
                        "Site maps are traced from the community map at gtadb.org (CC BY 4.0).\n\n© 2026 Sovereign Edge Inc. Licensed under the Apache License 2.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { uri.openUri(PRIVACY_URL) }) { Text("Privacy") }
                    TextButton(onClick = { uri.openUri(SOURCE_URL) }) { Text("Source code") }
                    TextButton(onClick = { showLicences = true }) { Text("Licences") }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showLicences) AlertDialog(
        onDismissRequest = { showLicences = false },
        confirmButton = { TextButton(onClick = { showLicences = false }) { Text("Close") } },
        title = { Text("Open-source licences") },
        text = {
            Text(
                OPEN_SOURCE.joinToString("\n\n") { (name, licence) -> "$name\n$licence" },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
    )

    if (confirmWipe) ConfirmDialog(
        title = "Erase all guide data?",
        text = "Every playthrough, list, written page, tick and map pin is deleted, along with your map picture. This can't be undone. Your API key stays.",
        confirmLabel = "Erase",
        onConfirm = {
            // On the app's scope, not the screen's: leaving Settings mid-way must not stop the guide coming back.
            app.scope.launch {
                app.repo.wipe()
                app.settings.setActivePlaythrough(0)
                // The built-in guide comes straight back; only the player's own additions and progress are gone.
                app.loadBuiltInGuide(force = true)
                app.mapFile.delete()
                app.settings.bumpMapVersion()
                app.generator.clearChat()
            }
        },
        onDismiss = { confirmWipe = false },
    )
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Tile(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Column(Modifier.padding(20.dp)) { content() } }
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    Row(modifier.bouncyClickable(onClick = onSelect).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Toggle(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private const val PRIVACY_URL = "https://github.com/sovereign-edge/getaway-guide/blob/main/PRIVACY.md"
private const val SOURCE_URL = "https://github.com/sovereign-edge/getaway-guide"

/** What the app is built from, and under which licence. */
private val OPEN_SOURCE = listOf(
    "AndroidX and Jetpack Compose (Google)" to "Apache License 2.0",
    "Kotlin and kotlinx.coroutines (JetBrains)" to "Apache License 2.0",
    "OkHttp (Square)" to "Apache License 2.0",
    "Anthropic Java SDK" to "MIT License",
    "Jackson (FasterXML)" to "Apache License 2.0",
    "Community map of Leonida, gtadb.org and contributors" to "Creative Commons Attribution 4.0; outlines simplified and redrawn",
)
