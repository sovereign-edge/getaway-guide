package com.sovereignedge.waypoint.ui.home

import com.sovereignedge.waypoint.ui.common.bouncyClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sovereignedge.waypoint.GuideApp
import com.sovereignedge.waypoint.R
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Playthrough
import com.sovereignedge.waypoint.data.Setup
import com.sovereignedge.waypoint.data.Style
import com.sovereignedge.waypoint.ui.SunsetBar
import com.sovereignedge.waypoint.ui.common.AppIcon
import com.sovereignedge.waypoint.ui.common.AppIconButton
import com.sovereignedge.waypoint.ui.common.ConfirmDialog
import com.sovereignedge.waypoint.ui.common.Tile
import com.sovereignedge.waypoint.ui.entries.kindIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val STEPS = 5

/**
 * The guided setup for a playthrough, new or existing: one question per screen (how you want to play, what you are
 * going after, the build for each character, how much the app should say), then a summary. Every answer can be
 * changed later by running it again from the playthrough list.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(app: GuideApp, playthroughId: Long, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val isNew = playthroughId == 0L
    var loaded by remember(playthroughId) { mutableStateOf<Playthrough?>(null) }
    var loadDone by remember(playthroughId) { mutableStateOf(isNew) }
    var name by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var setup by rememberSaveable(stateSaver = Saver<Setup, String>(save = { it.toJson() }, restore = { Setup.parse(it) })) { mutableStateOf(Setup()) }
    // True once the stored playthrough has been read into the fields; after that, restored answers win.
    var filledIn by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // Whether the player has touched goals or suggestions themselves; until then they follow the chosen styles.
    var goalsTouched by rememberSaveable { mutableStateOf(playthroughId != 0L) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(playthroughId) {
        if (!isNew) {
            loadDone = false
            val existing = withContext(Dispatchers.IO) { app.repo.playthroughNow(playthroughId) }
            loaded = existing
            if (existing != null && !filledIn) {
                name = existing.name
                notes = existing.notes
                setup = existing.setup
                filledIn = true
            }
            loadDone = true
        }
    }
    val target = loaded?.takeIf { it.id == playthroughId }
    val loadingEdit = !isNew && !loadDone
    val missingEdit = !isNew && loadDone && target == null
    val leave: () -> Unit = { if (step > 0) step-- else onDone() }
    BackHandler(onBack = leave)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "NEW PLAYTHROUGH" else "EDIT PLAYTHROUGH") },
                navigationIcon = { AppIconButton(if (step == 0) R.drawable.ic_close else R.drawable.ic_arrow_back, if (step == 0) "Cancel" else "Back", onClick = leave) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp)) {
            SunsetBar((step + 1f) / STEPS)
            Spacer(Modifier.height(18.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (missingEdit) {
                    Heading("Playthrough not found", "This playthrough could not be loaded. It may have been deleted.")
                } else if (loadingEdit && !filledIn) {
                    Heading("Loading playthrough…", "Reading your saved settings.")
                } else when (step) {
                    0 -> {
                        Heading("How do you want to play?", "Pick as many as fit. This sets sensible defaults for the next steps, which you can still change.")
                        OutlinedTextField(name, { name = it }, label = { Text("Name this run") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                        Style.all.forEach { style ->
                            val on = style.id in setup.styles
                            Choice(style.label, style.effect, on) {
                                val styles = if (on) setup.styles - style.id else setup.styles + style.id
                                setup = if (goalsTouched) setup.copy(styles = styles)
                                else setup.copy(styles = styles, goals = Style.goalsFor(styles), nearby = Style.nearbyFor(styles))
                            }
                        }
                    }
                    1 -> {
                        Heading("What are you going after?", "These are the game's own map groups. The app tracks and suggests only the ones you tick. The story is always tracked.")
                        Kind.MAP_GROUPS.forEach { kind ->
                            val on = kind.name in setup.goals
                            Row(
                                Modifier.fillMaxWidth().bouncyClickable {
                                    goalsTouched = true
                                    setup = setup.copy(goals = if (on) setup.goals - kind.name else setup.goals + kind.name)
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(on, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                AppIcon(kindIcon(kind), null, Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(kind.label, style = MaterialTheme.typography.titleMedium)
                                    Text(kind.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    2 -> {
                        Heading(
                            "What build are you aiming for?",
                            "The game has no skill tree. Each character has a Criminal Profile shaped by how you play, and three stats you train.",
                        )
                        listOf("Jason" to setup.jason, "Lucia" to setup.lucia).forEach { (who, value) ->
                            Text("$who's Criminal Profile", style = MaterialTheme.typography.titleMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("" to "No preference", "quiet" to "Quiet", "loud" to "Loud").forEach { (id, label) ->
                                    FilterChip(selected = value == id, onClick = { setup = if (who == "Jason") setup.copy(jason = id) else setup.copy(lucia = id) }, label = { Text(label) })
                                }
                            }
                            if (value.isNotEmpty()) Text(Setup.profileTip(value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(14.dp))
                        }
                        Text("Stats to keep up", style = MaterialTheme.typography.titleMedium)
                        Text("Tap in order of priority. Strength and Cardio fade if you stop training.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Setup.STATS.forEach { stat ->
                                val place = setup.stats.indexOf(stat)
                                FilterChip(
                                    selected = place >= 0,
                                    onClick = { setup = setup.copy(stats = if (place >= 0) setup.stats - stat else setup.stats + stat) },
                                    label = { Text((if (place >= 0) "${place + 1}. " else "") + stat.replaceFirstChar(Char::uppercase)) },
                                )
                            }
                        }
                        setup.stats.forEach { Text(Setup.statTip(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            setup.buildNotes, { setup = setup.copy(buildNotes = it) },
                            label = { Text("Anything else about the build (optional)") },
                            placeholder = { Text("Weapons, vehicles, rules you're setting yourself") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    3 -> {
                        Heading("How much should the guide say?", "This changes what you see, not what is in the guide. Full pages are always one tap away.")
                        Choice("Step by step", "Missions open one objective at a time, with the sketch map.", setup.stepByStep) { setup = setup.copy(stepByStep = true) }
                        Choice("Summaries only", "Missions open on their page; you read as much as you want.", !setup.stepByStep) { setup = setup.copy(stepByStep = false) }
                        Spacer(Modifier.height(14.dp))
                        Text("Suggestions near your current mission", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Setup.NEARBY_CHOICES.forEach { (count, label) ->
                                FilterChip(selected = setup.nearby == count, onClick = { goalsTouched = true; setup = setup.copy(nearby = count) }, label = { Text(label) })
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Hide the story ahead", style = MaterialTheme.typography.titleMedium)
                                Text("Mission names and summaries past the next one stay hidden until you get there.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(setup.hideAhead, { setup = setup.copy(hideAhead = it) })
                        }
                    }
                    else -> {
                        Heading(name.ifBlank { "Your playthrough" }, "Here's what the app will do. Go back to change anything.")
                        Summary("Play style", setup.styleLine().ifBlank { "No particular style" })
                        Summary("Going after", (listOf(Kind.MISSION) + Kind.MAP_GROUPS.filter { it.name in setup.goals }).joinToString(", ") { it.label })
                        Summary("Build", setup.buildLine().ifBlank { "No build set" })
                        Summary(
                            "Guide",
                            listOf(
                                if (setup.stepByStep) "Missions step by step" else "Mission summaries",
                                Setup.NEARBY_CHOICES.first { it.first == setup.nearby }.second.lowercase() + " nearby suggestions",
                                if (setup.hideAhead) "story ahead hidden" else "story ahead visible",
                            ).joinToString(", "),
                        )
                        if (!isNew) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(notes, { notes = it }, label = { Text("Where you are right now (optional)") }, modifier = Modifier.fillMaxWidth())
                            if (loadingEdit) {
                                Text(
                                    "Loading saved playthrough…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            } else if (target != null) {
                                TextButton(onClick = { confirmDelete = true }) { Text("Delete this playthrough", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (missingEdit) {
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Close") }
                } else {
                    if (step > 0) OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Back") }
                    val onFinalStep = step >= STEPS - 1
                    val canProceed = !saving && !loadingEdit && if (onFinalStep) (isNew || target != null) else (step > 0 || name.isNotBlank())
                    Button(
                        enabled = canProceed,
                        modifier = Modifier.weight(2f).height(52.dp),
                        onClick = {
                            if (step < STEPS - 1) step++ else if (!saving) {
                                val base = if (isNew) Playthrough(0, "", "", "", "", 0) else target ?: return@Button
                                scope.launch {
                                    saving = true
                                    try {
                                        val saved = base.copy(
                                            name = name, style = setup.styleLine(), build = setup.buildLine(), notes = notes, setup = setup,
                                        )
                                        val id = app.repo.savePlaythrough(saved)
                                        // A new playthrough becomes the one being played.
                                        if (isNew) app.settings.setActivePlaythrough(id)
                                        onDone()
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        },
                    ) {
                        Text(
                            when {
                                step < STEPS - 1 -> if (loadingEdit && !filledIn) "Loading…" else "Next"
                                isNew -> "Start playthrough"
                                loadingEdit -> "Loading…"
                                else -> "Save"
                            },
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) ConfirmDialog(
        title = "Delete this playthrough?",
        text = "Its progress and journal are deleted. The guide itself and your other playthroughs are not touched.",
        onConfirm = {
            scope.launch {
                app.repo.deletePlaythrough(playthroughId)
                app.ensureActivePlaythrough()
                onDone()
            }
        },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun Heading(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(16.dp))
}

/** A large tappable option with a line saying what it does. */
@Composable
private fun Choice(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    Tile(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        tone = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.bouncyClickable(onClick = onClick).fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
            Text(body, style = MaterialTheme.typography.bodySmall, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Summary(label: String, value: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
