package com.sovereignedge.waypoint.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sovereignedge.waypoint.GuideApp
import com.sovereignedge.waypoint.R
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Marker
import com.sovereignedge.waypoint.ui.common.AppIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

private val PIN_COLORS = listOf(
    Color(0xFFFF7EB6), Color(0xFF6FDCD3), Color(0xFFFFC46B), Color(0xFF9DB7FF),
    Color(0xFFB6F27A), Color(0xFFFF9B7A), Color(0xFFD7A6FF), Color(0xFF7AD7FF),
)

private fun pinColor(category: String) = PIN_COLORS[Math.floorMod(category.lowercase().hashCode(), PIN_COLORS.size)]

/** Where the map sits on screen: [base] is its size at scale 1, [offset] moves its centre away from the canvas centre. */
private data class MapView(val canvas: IntSize, val base: Size, val scale: Float, val offset: Offset) {
    private val center get() = Offset(canvas.width / 2f, canvas.height / 2f)

    fun toScreen(x: Float, y: Float) = center + offset + Offset((x - 0.5f) * base.width * scale, (y - 0.5f) * base.height * scale)

    /** A screen point as fractions of the map's width and height; outside 0..1 means off the map. */
    fun toMap(point: Offset): Offset {
        val local = point - center - offset
        return Offset(local.x / (base.width * scale) + 0.5f, local.y / (base.height * scale) + 0.5f)
    }

    /** Stops the map from being dragged further than half its own size, so it can't be lost off screen. */
    fun clamp(value: Offset, forScale: Float) = Offset(
        value.x.coerceIn(-base.width * forScale / 2, base.width * forScale / 2),
        value.y.coerceIn(-base.height * forScale / 2, base.height * forScale / 2),
    )
}

private const val MAX_SCALE = 12f
private const val MAX_IMAGE_SIDE = 3072

/**
 * A pan-and-zoom map with the player's own pins, opened from the home screen. The app ships no map artwork: the player imports a picture of
 * their map (a screenshot or a photo), and pins are stored as fractions of its width and height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(app: GuideApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val playthrough = settings.activePlaythrough
    val markers by remember(playthrough) { app.repo.markers(playthrough) }.collectAsStateWithLifecycle(emptyList())
    val image by produceState<ImageBitmap?>(null, settings.mapVersion) {
        value = withContext(Dispatchers.IO) { app.mapFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var canvas by remember { mutableStateOf(IntSize.Zero) }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    var editing by remember { mutableStateOf<Marker?>(null) }
    var showPinList by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { importMap(context, uri, app.mapFile) }
            if (ok) {
                scale = 1f
                offset = Offset.Zero
                app.settings.bumpMapVersion()
            } else {
                app.generator.message.value = "That picture couldn't be read."
            }
        }
    }

    // The map's size on screen at scale 1: fitted inside the canvas, keeping the picture's proportions.
    val aspect = image?.let { it.width.toFloat() / it.height } ?: 1f
    val base = if (canvas.height == 0) Size.Zero else {
        if (canvas.width.toFloat() / canvas.height > aspect) Size(canvas.height * aspect, canvas.height.toFloat()) else Size(canvas.width.toFloat(), canvas.width / aspect)
    }
    val view = MapView(canvas, base, scale, offset)

    val categories = markers.map { it.category }.distinct().sorted()
    val visible = markers.filter { it.category !in hidden }
    val visibleNow by rememberUpdatedState(visible)
    // The gesture blocks below are long-lived coroutines, so they read the current geometry through this.
    val viewNow by rememberUpdatedState(view)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { AppIconButton(R.drawable.ic_arrow_back, "Back", onClick = onBack) },
                title = {
                    Column {
                        Text("MY PINS")
                        Text(
                            if (markers.isEmpty()) "Long-press to drop a pin" else "${markers.count { it.done }} of ${markers.size} pins done",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (markers.isNotEmpty()) {
                        TextButton(onClick = { showPinList = true }) { Text("Pins (${visible.size})") }
                    }
                    AppIconButton(R.drawable.ic_center, "Reset view") { scale = 1f; offset = Offset.Zero }
                    AppIconButton(R.drawable.ic_image, "Import map picture") {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
            )
        },
    ) { padding ->
        val surface = MaterialTheme.colorScheme.surfaceContainerLow
        val grid = MaterialTheme.colorScheme.outlineVariant
        val ring = MaterialTheme.colorScheme.surface
        Box(Modifier.padding(padding).fillMaxSize()) {
            Canvas(
                Modifier.fillMaxSize().clipToBounds().onSizeChanged { canvas = it }
                    .semantics {
                        contentDescription = if (visible.isEmpty()) "Map with no visible pins" else "Map with ${visible.size} visible pins"
                        customActions = visible.map { marker ->
                            CustomAccessibilityAction(pinActionLabel(marker)) {
                                editing = marker
                                true
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, MAX_SCALE)
                            // Keep the point under the fingers still while zooming.
                            val anchor = centroid - Offset(size.width / 2f, size.height / 2f)
                            offset = viewNow.clamp((offset - anchor) * (next / scale) + anchor + pan, next)
                            scale = next
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { tap ->
                                val reach = 28.dp.toPx()
                                visibleNow.map { it to (viewNow.toScreen(it.x, it.y) - tap).let { d -> hypot(d.x, d.y) } }
                                    .filter { it.second <= reach }.minByOrNull { it.second }?.let { editing = it.first }
                            },
                            onLongPress = { press ->
                                val spot = viewNow.toMap(press)
                                if (spot.x in 0f..1f && spot.y in 0f..1f) editing = Marker(0, "", "", "", spot.x, spot.y)
                            },
                        )
                    },
            ) {
                if (base == Size.Zero) return@Canvas
                val topLeft = view.toScreen(0f, 0f)
                val drawn = Size(base.width * scale, base.height * scale)
                val picture = image
                if (picture != null) {
                    drawImage(
                        picture,
                        dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                        dstSize = IntSize(drawn.width.roundToInt(), drawn.height.roundToInt()),
                    )
                } else {
                    drawRect(surface, topLeft, drawn)
                    for (i in 0..8) {
                        val f = i / 8f
                        drawLine(grid, view.toScreen(f, 0f), view.toScreen(f, 1f), 1.dp.toPx())
                        drawLine(grid, view.toScreen(0f, f), view.toScreen(1f, f), 1.dp.toPx())
                    }
                }
                for (marker in visible) {
                    val at = view.toScreen(marker.x, marker.y)
                    val color = pinColor(marker.category).copy(alpha = if (marker.done) 0.4f else 1f)
                    drawCircle(ring, 11.dp.toPx(), at)
                    drawCircle(color, 8.dp.toPx(), at)
                    if (marker.done) drawCircle(ring, 8.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                }
            }

            if (categories.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach { name ->
                        FilterChip(
                            selected = name !in hidden,
                            onClick = { hidden = if (name in hidden) hidden - name else hidden + name },
                            label = { Text("$name ${markers.count { it.category == name }}") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                selectedContainerColor = pinColor(name).copy(alpha = 0.35f).compositeOverSurface(),
                                selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                    }
                }
            }

            if (image == null) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Add your map", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "No map artwork ships with this app. Import a screenshot or photo of your in-game map and pin things on it; until then you get a blank grid.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.align(Alignment.End),
                        ) { Text("Import picture") }
                    }
                }
            }
        }
    }

    if (showPinList) {
        ModalBottomSheet(onDismissRequest = { showPinList = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
                Text("VISIBLE PINS", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 24.dp))
                Text(
                    if (visible.isEmpty()) "All pin categories are currently hidden." else "Select a pin to view or edit it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(8.dp))
                visible.forEach { marker ->
                    Row(
                        Modifier.fillMaxWidth().clickable { showPinList = false; editing = marker }.padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                marker.title.ifBlank { "Untitled pin" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = listOfNotNull(
                                marker.category.takeIf { it.isNotBlank() },
                                "Done".takeIf { marker.done },
                            ).joinToString(" · ")
                            if (subtitle.isNotBlank()) {
                                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (marker.note.isNotBlank()) {
                                Text(
                                    marker.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { marker ->
        MarkerDialog(
            marker = marker,
            suggestions = (categories + Kind.REGIONAL.map { it.label }).distinct().take(12),
            onDismiss = { editing = null },
            canTick = playthrough != 0L,
            onSave = { saved, done ->
                scope.launch {
                    val id = app.repo.saveMarker(saved)
                    if (done != marker.done) app.repo.setMarkerDone(playthrough, id, done)
                }
                editing = null
            },
            onDelete = { scope.launch { app.repo.deleteMarker(marker.id) }; editing = null },
        )
    }
}

@Composable
private fun Color.compositeOverSurface(): Color {
    val under = MaterialTheme.colorScheme.surfaceContainerHigh
    return Color(
        red = red * alpha + under.red * (1 - alpha),
        green = green * alpha + under.green * (1 - alpha),
        blue = blue * alpha + under.blue * (1 - alpha),
    )
}

@Composable
private fun MarkerDialog(
    marker: Marker,
    suggestions: List<String>,
    canTick: Boolean,
    onDismiss: () -> Unit,
    onSave: (Marker, done: Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var title by remember { mutableStateOf(marker.title) }
    var category by remember { mutableStateOf(marker.category) }
    var note by remember { mutableStateOf(marker.note) }
    var done by remember { mutableStateOf(marker.done) }
    val isNew = marker.id == 0L
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New pin" else "Edit pin") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (suggestions.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { name -> AssistChip(onClick = { category = name }, label = { Text(name) }) }
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                // Whether a pin is done is tracked per playthrough.
                if (canTick) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(done, { done = it })
                    Text("Done in this playthrough")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onSave(marker.copy(title = title, category = category, note = note), done) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private fun pinActionLabel(marker: Marker): String {
    val title = marker.title.ifBlank { "Untitled pin" }
    val details = listOfNotNull(
        marker.category.takeIf { it.isNotBlank() },
        "done".takeIf { marker.done },
    ).joinToString(", ")
    return if (details.isEmpty()) "Edit pin $title" else "Edit pin $title ($details)"
}

/** Copies the chosen picture into app storage, scaled down so its longer side is at most [MAX_IMAGE_SIDE] pixels. */
internal fun importMap(context: Context, uri: Uri, target: File): Boolean {
    val temp = File(target.parentFile, target.name + ".tmp")
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_SIDE) sample *= 2
        val bitmap = context.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false
        // Photos carry their rotation as a tag rather than in the pixels; apply it, or a phone photo of a map lands sideways.
        val orientation = context.contentResolver.openInputStream(uri)!!.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val turn = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
            }
        }
        val upright = if (turn.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
        val compressed = try {
            temp.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        } finally {
            if (upright !== bitmap) upright.recycle()
            bitmap.recycle()
        }
        if (!compressed) {
            temp.delete()
            return false
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            return false
        }
        true
    }.getOrElse {
        temp.delete()
        false
    }
}
