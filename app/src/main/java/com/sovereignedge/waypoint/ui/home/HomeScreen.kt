package com.sovereignedge.waypoint.ui.home

import androidx.compose.ui.geometry.isSpecified
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import com.sovereignedge.waypoint.ui.common.Springs
import kotlinx.coroutines.delay
import com.sovereignedge.waypoint.ui.common.bouncyClickable
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sovereignedge.waypoint.GuideApp
import com.sovereignedge.waypoint.R
import com.sovereignedge.waypoint.data.Companion
import com.sovereignedge.waypoint.data.Entry
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Place
import com.sovereignedge.waypoint.data.Places
import com.sovereignedge.waypoint.data.Region
import com.sovereignedge.waypoint.data.Regions
import com.sovereignedge.waypoint.data.Setup
import com.sovereignedge.waypoint.ui.LocalNeedPlaythrough
import com.sovereignedge.waypoint.ui.common.AppIcon
import com.sovereignedge.waypoint.ui.common.AppIconButton
import com.sovereignedge.waypoint.ui.common.SpoilerRow
import com.sovereignedge.waypoint.ui.common.Spoilers
import com.sovereignedge.waypoint.ui.common.rememberStoryAhead
import com.sovereignedge.waypoint.ui.entries.kindIcon
import com.sovereignedge.waypoint.ui.map.importMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

private val REGION_COLORS = listOf(
    Color(0xFF8E6BFF), Color(0xFF4FB8E3), Color(0xFFFFA63D), Color(0xFF3FCF9A), Color(0xFFFF4F9A), Color(0xFFFFD166),
)
private val INK = Color(0xFF1A0B2E)

/** Everything pinned to one spot. [place] is null for a region's catch-all pin. */
private data class Pin(val region: Region, val place: Place?, val at: Pair<Float, Float>, val entries: List<Entry>) {
    val key: String get() = place?.name ?: "region:${region.name}"
}

/** What a pin's sheet lists. */
private data class PinSheet(val key: String, val title: String, val blurb: String, val entries: List<Entry>)

/** The sheet key for entries tied to no one region: statewide sets, or places the map can't position. */
private const val ACROSS_KEY = "across"

/** Where the whole map's "Across Leonida" marker sits: out in the open sea east of the mainland. */
private val ACROSS_AT = 0.85f to 0.8f

/**
 * The home screen: the map, edge to edge. Tapping a region flies the map into it and pins everything the guide knows
 * there (story missions, loot, easter eggs, collectibles, activities) to the towns and landmarks its text names.
 * With the player's own map picture imported, that picture is shown instead and regions are labels on it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    app: GuideApp,
    modifier: Modifier,
    onOpenList: (Kind, String) -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenPins: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNow: () -> Unit,
    onNewPlaythrough: () -> Unit,
    onOpenAi: () -> Unit,
) {
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val playthrough = settings.activePlaythrough
    val playthroughs by remember { app.repo.playthroughs() }.collectAsStateWithLifecycle(emptyList())
    val active = playthroughs.firstOrNull { it.id == playthrough }
    val placed by remember(playthrough) { app.repo.placed(playthrough) }.collectAsStateWithLifecycle(emptyList())
    val needPlaythrough = LocalNeedPlaythrough.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // The same picture the pins map uses. With one imported, it becomes the home map and the regions sit on it as labels.
    val image by produceState<ImageBitmap?>(null, settings.mapVersion) {
        value = withContext(Dispatchers.IO) { app.mapFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (withContext(Dispatchers.IO) { importMap(context, uri, app.mapFile) }) app.settings.bumpMapVersion()
            else app.generator.message.value = "That picture couldn't be read."
        }
    }

    var openName by rememberSaveable { mutableStateOf<String?>(null) }
    val open = Regions.all.firstOrNull { it.name == openName }
    var hidden by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var pinSheet by remember { mutableStateOf<String?>(null) }
    var showOpenPins by remember { mutableStateOf(false) }
    var topicsFor by remember { mutableStateOf<Region?>(null) }
    BackHandler(enabled = open != null) { openName = null }

    // What is pinned where, across the whole map: an entry goes to the place its text names, or failing that to its
    // region's catch-all pin. The map shows one region's pins when it is open, and all of them once pinched in.
    val located = remember(placed) {
        placed.map { entry ->
            val place = Places.locate(entry)
            Triple(place?.let { Regions.at(it.x, it.y) } ?: Regions.all.firstOrNull { it.name == entry.region }, place, entry)
        }
    }
    // Entries tied to no region (statewide sets, unplaced spots) would otherwise never reach the map.
    val acrossLeonida = remember(located) { located.filter { it.first == null }.map { it.third } }
    val pins = remember(located, hidden) {
        located.filter { it.third.kind.name !in hidden }
            .mapNotNull { (region, place, entry) -> region?.let { Triple(it, place, entry) } }
            .groupBy({ it.first to it.second }, { it.third })
            // The catch-all pin sits on the region's name; for the Keys, whose name is out at sea, in the middle of the chain.
            .map { (where, entries) ->
                val (region, place) = where
                Pin(region, place, place?.let { it.x to it.y } ?: if (region.area.isEmpty()) region.focus else region.label, entries)
            }
    }
    // Only the groups that have something in the open region get a filter chip.
    val kindsHere = remember(open, placed) {
        val region = open ?: return@remember emptyList<Kind>()
        val here = placed.filter { entry -> Places.locate(entry)?.let { Regions.at(it.x, it.y) == region } ?: (entry.region == region.name) }.map { it.kind }.toSet()
        Kind.REGIONAL.filter { it in here }
    }
    val openPins = remember(open, pins) {
        if (open == null) emptyList() else pins.filter { it.region == open }.sortedWith(compareBy<Pin>({ it.place == null }, { it.place?.name ?: "" }))
    }
    val standing = remember(placed, active) { Companion.standing(placed, active?.setup ?: Setup()) }
    val picture = image

    Box(modifier.fillMaxSize()) {
        if (picture != null) {
            PictureMap(placed, picture, settings.regionAnchors, Modifier.fillMaxSize(), onPick = { topicsFor = it }) { region, x, y ->
                app.settings.setRegionAnchor(region.name, x, y)
            }
        } else {
            DrawnMap(placed, open, pins, acrossLeonida, Modifier.fillMaxSize(), onOpenRegion = { openName = it?.name }, onOpenPin = { pinSheet = it.key }, onOpenAcross = { pinSheet = ACROSS_KEY })
        }

        // ---------- Top: where you are, or the open region ----------
        Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), modifier = Modifier.weight(1f, fill = false)) {
                if (open != null) {
                    Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIconButton(R.drawable.ic_arrow_back, "Back to the whole map") { openName = null }
                        Column {
                            Text(open.name.uppercase(), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            Text(open.tagline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    val next = standing.next
                    Column(Modifier.bouncyClickable { if (active == null) onNewPlaythrough() else onOpenNow() }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(active?.name?.uppercase() ?: "GETAWAY GUIDE", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                active == null -> "Tap to start a playthrough"
                                next != null -> "Next: ${next.title}"
                                else -> "Story complete"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)) {
                Row {
                    AppIconButton(R.drawable.ic_image, "Use my own map picture") { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    AppIconButton(R.drawable.ic_pin, "My pins", onClick = onOpenPins)
                    AppIconButton(R.drawable.ic_settings, "Settings", onClick = onOpenSettings)
                }
            }
        }

        // ---------- Bottom: what to show in the open region, and the AI button ----------
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 10.dp)) {
            ExtendedFloatingActionButton(
                onClick = onOpenAi,
                icon = { AppIcon(R.drawable.ic_sparkle, null, Modifier.size(20.dp)) },
                text = { Text("AI") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 8.dp),
            )
            if (picture != null) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Regions.all.forEach { region ->
                        val rows = placed.filter { it.region == region.name }
                        val count = if (rows.isEmpty()) "" else " ${rows.count { it.done }}/${rows.size}"
                        FilterChip(
                            selected = false,
                            onClick = { topicsFor = region },
                            label = { Text("${region.name}$count") },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        )
                    }
                }
            } else if (open != null) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    kindsHere.forEach { kind ->
                        val on = kind.name !in hidden
                        FilterChip(
                            selected = on,
                            onClick = { hidden = if (on) hidden + kind.name else hidden - kind.name },
                            label = { Text(kind.label) },
                            leadingIcon = { AppIcon(kindIcon(kind), null, Modifier.size(16.dp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                selectedContainerColor = kindColor(kind),
                                selectedLabelColor = INK,
                                selectedLeadingIconColor = INK,
                            ),
                        )
                    }
                    if (openPins.isNotEmpty()) {
                        FilterChip(
                            selected = false,
                            onClick = { showOpenPins = true },
                            label = { Text("Pins (${openPins.size})") },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { topicsFor = open },
                        label = { Text("Lists") },
                        colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                    )
                }
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Regions.all.forEach { region ->
                        val rows = placed.filter { it.region == region.name }
                        val count = if (rows.isEmpty()) "" else " ${rows.count { it.done }}/${rows.size}"
                        FilterChip(
                            selected = false,
                            onClick = { openName = region.name },
                            label = { Text("${region.name}$count") },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        )
                    }
                    if (acrossLeonida.isNotEmpty()) {
                        FilterChip(
                            selected = false,
                            onClick = { pinSheet = ACROSS_KEY },
                            label = { Text("Across Leonida (${acrossLeonida.size})") },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        )
                    }
                }
            }
        }
    }

    // ---------- Sheets ----------
    val ahead = rememberStoryAhead(app)
    val shownPin = pins.firstOrNull { it.key == pinSheet }
    val sheet = when {
        shownPin != null -> PinSheet(
            shownPin.key,
            shownPin.place?.name ?: "Around ${shownPin.region.name}",
            if (shownPin.place != null) "The pin marks the area, not the exact spot. Each page says where to look."
            else "These are somewhere in ${shownPin.region.name}, at a place the map can't position yet. Each page says where to look.",
            shownPin.entries,
        )
        pinSheet == ACROSS_KEY && acrossLeonida.isNotEmpty() -> PinSheet(
            ACROSS_KEY, "Across Leonida",
            "These are spread across the state, or at places the map can't position yet. Each page says where to look.",
            acrossLeonida,
        )
        else -> null
    }
    if (sheet != null) {
        ModalBottomSheet(onDismissRequest = { pinSheet = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(sheet.title.uppercase(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 24.dp))
                Text(
                    sheet.blurb,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(8.dp))
                // A pin can hold several types; with more than one, chips narrow the list to one of them.
                var only by remember(sheet.key) { mutableStateOf<Kind?>(null) }
                val kindsInPin = Kind.REGIONAL.filter { k -> sheet.entries.any { it.kind == k } }
                if (kindsInPin.size > 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = only == null, onClick = { only = null }, label = { Text("All ${sheet.entries.size}") })
                        kindsInPin.forEach { kind ->
                            FilterChip(
                                selected = only == kind,
                                onClick = { only = if (only == kind) null else kind },
                                label = { Text("${kind.label} ${sheet.entries.count { it.kind == kind }}") },
                                leadingIcon = { AppIcon(kindIcon(kind), null, Modifier.size(16.dp)) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = kindColor(kind), selectedLabelColor = INK, selectedLeadingIconColor = INK),
                            )
                        }
                    }
                }
                sheet.entries.filter { only == null || it.kind == only }.sortedBy { Kind.REGIONAL.indexOf(it.kind) }.forEach { entry ->
                    if (ahead(entry)) {
                        SpoilerRow { Spoilers.reveal(entry.id) }
                        return@forEach
                    }
                    Row(
                        Modifier.fillMaxWidth().bouncyClickable { pinSheet = null; onOpenEntry(entry.id) }.padding(start = 12.dp, end = 20.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = entry.done, onCheckedChange = { done ->
                            if (playthrough == 0L) needPlaythrough() else scope.launch { app.repo.setEntryDone(playthrough, entry.id, done) }
                        })
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(entry.kind.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = kindColor(entry.kind))
                            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (entry.summary.isNotBlank()) {
                                Text(entry.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOpenPins && open != null) {
        ModalBottomSheet(onDismissRequest = { showOpenPins = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
                Text("${open.name.uppercase()} PINS", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 24.dp))
                Text(
                    "Choose a pin to inspect the entries located there.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(8.dp))
                openPins.forEach { pin ->
                    val title = pin.place?.name ?: "Around ${pin.region.name}"
                    Row(
                        Modifier.fillMaxWidth().bouncyClickable { showOpenPins = false; pinSheet = pin.key }.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${pin.entries.count { it.done }}/${pin.entries.size} done",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AppIcon(R.drawable.ic_chevron, null, Modifier.padding(start = 8.dp).size(20.dp))
                    }
                }
            }
        }
    }

    topicsFor?.let { region ->
        ModalBottomSheet(onDismissRequest = { topicsFor = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(region.name.uppercase(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 24.dp))
                Text(region.tagline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
                Spacer(Modifier.height(12.dp))
                Kind.REGIONAL.forEach { kind ->
                    val rows = placed.filter { it.kind == kind && it.region == region.name }
                    // The story is always offered; a map group only when it has something in this region.
                    if (rows.isEmpty() && kind != Kind.MISSION) return@forEach
                    Row(
                        Modifier.fillMaxWidth().bouncyClickable { topicsFor = null; onOpenList(kind, region.name) }.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(kindIcon(kind), null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(kind.label, style = MaterialTheme.typography.titleMedium)
                            Text(kind.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (rows.isEmpty()) "—" else "${rows.count { it.done }}/${rows.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppIcon(R.drawable.ic_chevron, null, Modifier.padding(start = 8.dp).size(20.dp))
                    }
                }
                if (picture != null) {
                    TextButton(onClick = { topicsFor = null; app.mapFile.delete(); app.settings.bumpMapVersion() }, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("Go back to the drawn map")
                    }
                }
            }
        }
    }
}

/**
 * The drawn map with its camera. With no region open it shows the whole of Leonida with a name and a count on each
 * region; opening one flies in, fades the others, names the places and pins what is there. The player can also pinch
 * and drag freely: pinched in far enough, the whole-map view names places and shows every pin as well, and pinching an
 * open region back out to the whole map closes it.
 */
@Composable
private fun DrawnMap(
    placed: List<Entry>,
    open: Region?,
    pins: List<Pin>,
    across: List<Entry>,
    modifier: Modifier,
    onOpenRegion: (Region?) -> Unit,
    onOpenPin: (Pin) -> Unit,
    onOpenAcross: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val halo = Shadow(Color(0xCC0B1E2A), Offset(0f, 1f), 6f)
    val regionLabel = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleSmall.fontSize, color = Color.White, shadow = halo)
    val countLabel = MaterialTheme.typography.labelMedium.copy(color = Color.White, shadow = halo)
    val countyLabel = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.5.sp, color = Color.White.copy(alpha = 0.72f), shadow = halo)
    val placeLabel = MaterialTheme.typography.labelMedium.copy(color = Color.White, shadow = halo)
    val pinCount = MaterialTheme.typography.labelLarge.copy(color = INK)

    // The camera: animated when a region opens or closes, moved directly by the player's fingers.
    val zoom = remember { Animatable(1f) }
    val focusX = remember { Animatable(0.5f) }
    val focusY = remember { Animatable(0.5f) }
    LaunchedEffect(open) {
        launch { zoom.animateTo(open?.zoom ?: 1f, Springs.settle()) }
        launch { focusX.animateTo(open?.focus?.first ?: 0.5f, Springs.settle()) }
        launch { focusY.animateTo(open?.focus?.second ?: 0.5f, Springs.settle()) }
    }
    val detailed = open != null || zoom.value >= DETAIL_ZOOM
    val shown = when {
        open != null -> pins.filter { it.region == open }
        detailed -> pins
        else -> emptyList()
    }
    // Each pin pops in on a spring when it appears: a region opening, pinching into detail, or a type chip switched on.
    // While the camera is still flying, the pop waits a moment so pins land with it.
    val grown = remember { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val shownKeys = shown.map { it.key }.toSet()
    LaunchedEffect(shownKeys) {
        grown.keys.retainAll(shownKeys)
        val fresh = shownKeys.filter { it !in grown }
        fresh.forEach { grown[it] = Animatable(0f) }
        if (fresh.isNotEmpty() && zoom.isRunning) delay(160)
        // Every pin not yet fully grown carries on, including ones a cancelled earlier run left part-way.
        grown.keys.filter { (grown[it]?.value ?: 1f) < 1f }.sortedBy { it !in fresh }.forEachIndexed { i, key ->
            launch { delay(i.coerceAtMost(12) * 18L); grown[key]?.animateTo(1f, Springs.pop()) }
        }
    }
    // A pin squishes while it is held, then springs back.
    var held by remember { mutableStateOf<String?>(null) }
    var lastHeld by remember { mutableStateOf<String?>(null) }
    val squish by animateFloatAsState(if (held != null) 0.82f else 1f, Springs.press(), label = "pin press")
    // Back, with no region open but the map pinched in, returns to the whole map.
    BackHandler(enabled = open == null && zoom.value > 1.05f) {
        scope.launch { zoom.animateTo(1f, Springs.settle()) }
        scope.launch { focusX.animateTo(0.5f, Springs.settle()) }
        scope.launch { focusY.animateTo(0.5f, Springs.settle()) }
    }

    // The gesture handlers are long-lived coroutines, so they read the current pins and callbacks through these.
    val pinsNow by rememberUpdatedState(shown)
    val openNow by rememberUpdatedState(open)
    val openRegion by rememberUpdatedState(onOpenRegion)
    val openPin by rememberUpdatedState(onOpenPin)
    val openAcross by rememberUpdatedState(onOpenAcross)
    val acrossNow by rememberUpdatedState(across)

    Canvas(
        modifier
            .semantics {
                contentDescription = if (open != null) {
                    "${open.name} map with ${shown.size} pins"
                } else {
                    "Leonida map with ${Regions.all.size} regions"
                }
                customActions = buildList {
                    if (open == null) {
                        Regions.all.forEach { region ->
                            val rows = placed.filter { it.region == region.name }
                            val count = if (rows.isEmpty()) "" else ", ${rows.count { it.done }} of ${rows.size} done"
                            add(CustomAccessibilityAction("Open ${region.name}$count") {
                                openRegion(region)
                                true
                            })
                        }
                        if (across.isNotEmpty()) {
                            add(CustomAccessibilityAction("Open Across Leonida, ${across.size} entries") {
                                openAcross()
                                true
                            })
                        }
                    } else {
                        add(CustomAccessibilityAction("Back to the whole map") {
                            openRegion(null)
                            true
                        })
                    }
                    shown.forEach { pin ->
                        val title = pin.place?.name ?: "Around ${pin.region.name}"
                        add(CustomAccessibilityAction("Open $title, ${pin.entries.size} entries") {
                            openPin(pin)
                            true
                        })
                    }
                }
            }
            .pointerInput(Unit) {
                // Pinch and drag. Past the zoom limits the map stretches a little and springs back on release; a
                // drag let go while moving keeps gliding and eases to a stop.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    scope.launch { zoom.stop(); focusX.stop(); focusY.stop() }
                    val tracker = VelocityTracker()
                    var moving = false
                    var pinched = false
                    var travelled = 0f
                    var scaled = 1f
                    // When the finger last moved, and when it lifted: a hold before release means no glide.
                    var lastMoveAt = 0L
                    var liftedAt = 0L
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        val factor = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (!moving) {
                            travelled += pan.getDistance()
                            scaled *= factor
                            moving = travelled > viewConfiguration.touchSlop || abs(1f - scaled) * size.width / 2f > viewConfiguration.touchSlop
                        }
                        if (moving) {
                            if (event.changes.count { it.pressed } > 1) pinched = true
                            val canvas = Size(size.width.toFloat(), size.height.toFloat())
                            // A pointer-up event can have no centroid (NaN); moving the camera by it would wreck every value.
                            val centroid = event.calculateCentroid(useCurrent = false)
                            val next = if (centroid.isSpecified && centroid.x.isFinite() && centroid.y.isFinite()) {
                                MapCamera(canvas, zoom.value, focusX.value, focusY.value).moved(centroid, pan, factor, elastic = true)
                            } else null
                            if (next != null && next.zoom.isFinite() && next.focusX.isFinite() && next.focusY.isFinite()) {
                                scope.launch { zoom.snapTo(next.zoom); focusX.snapTo(next.focusX); focusY.snapTo(next.focusY) }
                            }
                            event.changes.firstOrNull { it.pressed }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                            if (event.changes.any { it.positionChanged() }) lastMoveAt = event.changes.maxOf { it.uptimeMillis }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                            // Pinching an open region all the way back out closes it.
                            if (openNow != null && next != null && next.zoom <= 1.08f) openRegion(null)
                        }
                        liftedAt = event.changes.maxOf { it.uptimeMillis }
                    } while (event.changes.any { it.pressed })
                    if (!moving) return@awaitEachGesture

                    val canvas = Size(size.width.toFloat(), size.height.toFloat())
                    val camera = MapCamera(canvas, zoom.value, focusX.value, focusY.value)
                    val home = camera.settled()
                    if (home.zoom != camera.zoom) {
                        // Stretched past a limit: spring back with a little overshoot.
                        scope.launch { zoom.animateTo(home.zoom, Springs.pop()) }
                        scope.launch { focusX.animateTo(home.focusX, Springs.settle()) }
                        scope.launch { focusY.animateTo(home.focusY, Springs.settle()) }
                    } else if (!pinched && liftedAt - lastMoveAt < 80L) {
                        val range = camera.focusRange() ?: return@awaitEachGesture
                        val (vx, vy) = camera.focusVelocity(tracker.calculateVelocity().let { Offset(it.x, it.y) })
                        // Where a natural slow-down would stop, kept on the map, reached with an ease-out: the drag carries on
                        // and comes to rest. An ease-out never overshoots, so the glide cannot pass the map's edge.
                        val decay = exponentialDecay<Float>(frictionMultiplier = 1.6f)
                        val glide = tween<Float>(durationMillis = 650, easing = LinearOutSlowInEasing)
                        if (vx.isFinite() && vy.isFinite() && camera.focusX.isFinite() && camera.focusY.isFinite()) {
                            val tx = decay.calculateTargetValue(camera.focusX, vx).coerceIn(range)
                            val ty = decay.calculateTargetValue(camera.focusY, vy).coerceIn(range)
                            scope.launch { focusX.animateTo(tx, glide) }
                            scope.launch { focusY.animateTo(ty, glide) }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { at ->
                        val camera = MapCamera(Size(size.width.toFloat(), size.height.toFloat()), zoom.value, focusX.value, focusY.value)
                        val under = pinsNow.zip(pinSpots(camera, pinsNow, PIN_GAP.toPx())).firstOrNull { (_, spot) -> (spot - at).getDistance() <= 30.dp.toPx() }?.first?.key
                            ?: ACROSS_KEY.takeIf { openNow == null && acrossNow.isNotEmpty() && (camera.at(ACROSS_AT) - at).getDistance() <= 30.dp.toPx() }
                        if (under != null) {
                            held = under
                            lastHeld = under
                            tryAwaitRelease()
                            held = null
                        }
                    },
                ) { tap ->
                    val camera = MapCamera(Size(size.width.toFloat(), size.height.toFloat()), zoom.value, focusX.value, focusY.value)
                    // A pin under the finger wins over the region beneath it.
                    val pin = pinsNow.zip(pinSpots(camera, pinsNow, PIN_GAP.toPx())).map { (pin, spot) -> pin to (spot - tap).let { d -> hypot(d.x, d.y) } }
                        .filter { it.second <= 30.dp.toPx() }.minByOrNull { it.second }?.first
                    val nearAcross = openNow == null && acrossNow.isNotEmpty() && (camera.at(ACROSS_AT) - tap).let { d -> hypot(d.x, d.y) } <= 30.dp.toPx()
                    if (pin != null) {
                        openPin(pin)
                    } else if (nearAcross) {
                        openAcross()
                    } else {
                        val (x, y) = camera.toMap(tap)
                        val region = Regions.at(x, y)
                        if (region != null && region != openNow) openRegion(region)
                    }
                }
            },
    ) {
        val camera = MapCamera(size, zoom.value, focusX.value, focusY.value)
        drawLeonida(camera, open?.name)

        // Space already taken by a pin or a name, so later names can keep clear of it.
        val taken = mutableListOf<Rect>()

        /**
         * Writes [text] centred on [centre], [below] it when given. With [above] as well, a name that would land on
         * something already drawn tries that spot instead, and is left out if both are taken.
         */
        fun label(text: String, style: TextStyle, centre: Offset, below: Float = 0f, above: Float? = null) {
            val measured = measurer.measure(text, style)
            // Off-screen names are skipped rather than squeezed against the edge.
            if (centre.x < -40f || centre.x > size.width + 40f || centre.y < -40f || centre.y > size.height + 40f) return
            val left = (centre.x - measured.size.width / 2f).coerceIn(4.dp.toPx(), (size.width - measured.size.width - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
            val tops = listOfNotNull(centre.y + below - if (below == 0f) measured.size.height / 2f else 0f, above?.let { centre.y - it - measured.size.height })
            val box = { top: Float -> Rect(Offset(left, top), Size(measured.size.width.toFloat(), measured.size.height.toFloat())) }
            val top = if (above == null) tops.first() else tops.firstOrNull { t -> taken.none { it.overlaps(box(t)) } } ?: return
            taken += box(top)
            drawText(measured, topLeft = Offset(left, top))
        }

        if (open == null) {
            Regions.counties.forEach { (name, where) -> label(name.uppercase(), countyLabel, camera.at(where)) }
            Regions.all.forEach { region ->
                val rows = placed.filter { it.region == region.name }
                val centre = camera.at(region.label)
                // Pinched in, the region's catch-all pin takes the place of its count.
                label(region.name.uppercase(), regionLabel, centre, below = if (detailed) -30.dp.toPx() else 0f)
                if (rows.isNotEmpty() && !detailed) label("${rows.count { it.done }}/${rows.size}", countLabel, centre, below = 10.dp.toPx())
            }
            // Statewide entries and places the map can't position share one marker out at sea.
            if (across.isNotEmpty()) {
                val spot = camera.at(ACROSS_AT)
                val radius = 15.dp.toPx() * (if (lastHeld == ACROSS_KEY) squish else 1f)
                drawCircle(Color(0x66000000), radius + 3.dp.toPx(), spot + Offset(0f, 2.dp.toPx()))
                drawCircle(Color.White, radius + 2.dp.toPx(), spot)
                drawCircle(Color(0xFF16323F), radius, spot)
                drawCircle(Color.White.copy(alpha = 0.8f), radius - 3.dp.toPx(), spot, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))))
                val count = measurer.measure(across.size.toString(), pinCount.copy(color = Color.White))
                drawText(count, topLeft = Offset(spot.x - count.size.width / 2f, spot.y - count.size.height / 2f))
                label("ACROSS LEONIDA", countyLabel.copy(color = Color.White), spot, below = radius + 4.dp.toPx())
                taken += Rect(spot, radius + 2.dp.toPx())
            }
            if (!detailed) return@Canvas
        }

        // Detail: name every known place in view, then pin what the guide has there.
        val pinned = shown.mapNotNull { it.place?.name }.toSet()
        Places.all.filter { it.name !in pinned && (open == null || Regions.at(it.x, it.y) == open) }.forEach { place ->
            val spot = camera.at(place.x to place.y)
            drawCircle(Color.White.copy(alpha = 0.85f), 3.dp.toPx(), spot)
            label(place.name, placeLabel.copy(color = Color.White.copy(alpha = 0.8f)), spot, below = 5.dp.toPx())
        }
        val spots = pinSpots(camera, shown, PIN_GAP.toPx())
        shown.zip(spots).forEach { (pin, spot) -> taken += Rect(spot, 18.dp.toPx()) }
        shown.zip(spots).forEach { (pin, spot) ->
            val allDone = pin.entries.all { it.done }
            // The pin takes the colour of whatever there is most of at that place.
            val colour = kindColor(pin.entries.groupingBy { it.kind }.eachCount().maxBy { it.value }.key)
            val grow = grown[pin.key]?.value ?: 1f
            val radius = (if (pin.entries.size > 9) 17.dp.toPx() else 14.dp.toPx()) * grow * (if (lastHeld == pin.key) squish else 1f)
            if (radius < 4f) return@forEach
            drawCircle(Color(0x66000000), radius + 3.dp.toPx(), spot + Offset(0f, 2.dp.toPx()))
            drawCircle(Color.White, radius + 2.dp.toPx(), spot)
            drawCircle(colour.copy(alpha = if (allDone) 0.45f else 1f), radius, spot)
            // The catch-all pin is ringed with dashes: it stands for the region, not for a spot.
            if (pin.place == null) drawCircle(INK, radius - 3.dp.toPx(), spot, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))))
            if (grow > 0.6f) {
                val count = measurer.measure(pin.entries.size.toString(), pinCount)
                drawText(count, topLeft = Offset(spot.x - count.size.width / 2f, spot.y - count.size.height / 2f))
            }
            label(pin.place?.name ?: "Around ${pin.region.name}", placeLabel, spot, below = radius + 3.dp.toPx(), above = radius + 3.dp.toPx())
        }
    }
}

/**
 * The player's own picture as the map: one label per region, where a tap picks the nearest label and a label can be
 * held and dragged to where that region really is on their map.
 */
@Composable
private fun PictureMap(
    placed: List<Entry>,
    image: ImageBitmap,
    saved: Map<String, Pair<Float, Float>>,
    modifier: Modifier,
    onPick: (Region) -> Unit,
    onMove: (Region, Float, Float) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleSmall.fontSize, color = INK)
    val outline = MaterialTheme.colorScheme.background
    val aspect = image.width.toFloat() / image.height
    // A label being dragged, before it is saved on release.
    var dragging by remember { mutableStateOf<Pair<Region, Offset>?>(null) }

    val pick by rememberUpdatedState(onPick)
    val move by rememberUpdatedState(onMove)
    val aspectNow by rememberUpdatedState(aspect)
    // Read through state, not through a captured function: the gesture coroutines below outlive any one composition.
    val savedNow by rememberUpdatedState(saved)
    val anchor = { region: Region -> dragging?.takeIf { it.first == region }?.second?.let { it.x to it.y } ?: savedNow[region.name] ?: region.label }
    Canvas(
        modifier
            .semantics {
                contentDescription = "Imported map with ${Regions.all.size} regions"
                customActions = Regions.all.map { region ->
                    val rows = placed.filter { it.region == region.name }
                    val count = if (rows.isEmpty()) "" else ", ${rows.count { it.done }} of ${rows.size} done"
                    CustomAccessibilityAction("Open ${region.name}$count") {
                        pick(region)
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val rect = mapRect(Size(size.width.toFloat(), size.height.toFloat()), aspectNow)
                    val x = (tap.x - rect.left) / rect.width
                    val y = (tap.y - rect.top) / rect.height
                    Regions.all.takeIf { x in 0f..1f && y in 0f..1f }?.minByOrNull { r -> anchor(r).let { hypot(it.first - x, it.second - y) } }?.let { pick(it) }
                }
            }
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start ->
                        val rect = mapRect(Size(size.width.toFloat(), size.height.toFloat()), aspectNow)
                        val x = (start.x - rect.left) / rect.width
                        val y = (start.y - rect.top) / rect.height
                        Regions.all.minByOrNull { r -> anchor(r).let { hypot(it.first - x, it.second - y) } }
                            ?.takeIf { r -> anchor(r).let { hypot((it.first - x) * rect.width, (it.second - y) * rect.height) } < 56.dp.toPx() }
                            ?.let { dragging = it to Offset(x, y) }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        val rect = mapRect(Size(size.width.toFloat(), size.height.toFloat()), aspectNow)
                        dragging = dragging?.let { (region, at) ->
                            region to Offset((at.x + amount.x / rect.width).coerceIn(0f, 1f), (at.y + amount.y / rect.height).coerceIn(0f, 1f))
                        }
                    },
                    onDragEnd = { dragging?.let { (region, at) -> move(region, at.x, at.y) }; dragging = null },
                    onDragCancel = { dragging = null },
                )
            },
    ) {
        val rect = mapRect(size, aspect)
        drawImage(image, dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()), dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()))
        Regions.all.forEachIndexed { index, region ->
            val rows = placed.filter { it.region == region.name }
            val text = region.name.uppercase() + if (rows.isEmpty()) "" else "  ${rows.count { it.done }}/${rows.size}"
            val label = measurer.measure(text, labelStyle)
            val (ax, ay) = anchor(region)
            val centre = Offset(rect.left + ax * rect.width, rect.top + ay * rect.height)
            val pad = Offset(10.dp.toPx(), 5.dp.toPx())
            val box = Size(label.size.width + pad.x * 2, label.size.height + pad.y * 2)
            val corner = Offset(
                (centre.x - box.width / 2).coerceIn(0f, (size.width - box.width).coerceAtLeast(0f)),
                (centre.y - box.height / 2).coerceIn(0f, (size.height - box.height).coerceAtLeast(0f)),
            )
            drawRoundRect(outline, corner - Offset(2.dp.toPx(), 2.dp.toPx()), Size(box.width + 4.dp.toPx(), box.height + 4.dp.toPx()), CornerRadius(box.height))
            drawRoundRect(REGION_COLORS[index % REGION_COLORS.size].copy(alpha = if (dragging?.first == region) 0.7f else 1f), corner, box, CornerRadius(box.height))
            drawText(label, topLeft = corner + pad)
        }
    }
}

/** How far apart two pins must sit on screen to be told apart and tapped. */
private val PIN_GAP = 40.dp

/**
 * Where each pin is drawn. Pins at named places sit on the place. A region's catch-all pin sits on the region's name,
 * but steps aside when that would put it on top of another pin, so both can be read and tapped.
 */
private fun pinSpots(camera: MapCamera, pins: List<Pin>, gap: Float): List<Offset> {
    val fixed = pins.map { if (it.place != null) camera.at(it.at) else null }
    val placed = fixed.filterNotNull().toMutableList()
    val steps = listOf(Offset(0f, 1f), Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, -1f), Offset(1f, 1f), Offset(-1f, 1f))
    return pins.mapIndexed { index, pin ->
        fixed[index] ?: run {
            val home = camera.at(pin.at)
            val clear = { at: Offset -> placed.none { hypot(it.x - at.x, it.y - at.y) < gap } }
            val spot = if (clear(home)) home else (1..3).asSequence().flatMap { ring -> steps.asSequence().map { home + it * (gap * ring) } }.firstOrNull(clear) ?: home
            placed += spot
            spot
        }
    }
}
