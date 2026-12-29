package io.github.ttabouch12.tunewrist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.InlineSlider
import androidx.wear.compose.material.InlineSliderDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.Icon as WearIcon

@Composable
fun LibraryScreen(folder: String, title: String, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val song by Phone.song.collectAsState()
    var rows by remember { mutableStateOf(Phone.remembered(folder)) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        val fresh = Phone.browse(ctx, folder)
        if (fresh.error == null || rows == null) rows = fresh
    }
    ListPage(title) {
        if (folder.isEmpty()) item {
            Entry("Now playing", if (song.active) song.title else "", R.drawable.ic_play) { go("player") }
        }
        rows(rows, "Nothing here", retry = { rows = null; tries++ }) { row ->
            Entry(row.title, row.subtitle) {
                if (row.folder) go(folderRoute(row)) else {
                    Phone.send(ctx, "item", row.id)
                    go("player")
                }
            }
        }
        if (folder.isEmpty()) item { Entry("Settings", "", R.drawable.ic_settings) { go("settings") } }
    }
}

@Composable
fun QueueScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<Rows?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) { rows = Phone.queue(ctx) }
    ListPage("Queue") {
        rows(rows, "YouTube Music is not sharing its queue", { rows = null; tries++ }) { row ->
            Entry(row.title, row.subtitle, color = if (row.current) Accent else Color.White) {
                Phone.send(ctx, "queue", row.id)
                go("player")
            }
        }
    }
}

@Composable
fun SoundScreen() {
    val ctx = LocalContext.current
    val song by Phone.song.collectAsState()
    ListPage("Volume ${song.volume}") {
        item {
            Bar(song.volume.toFloat(), song.volumeMax.toFloat(), song.volumeMax, "volume") {
                Phone.send(ctx, "volume", it.toInt().toString())
            }
        }
        if (song.duration > 0) {
            item { ListHeader { Text("${clock(position(song))} / ${clock(song.duration)}") } }
            item {
                Bar(position(song).toFloat(), song.duration.toFloat(), 20, "position") {
                    Phone.send(ctx, "seek", it.toLong().toString())
                }
            }
        }
    }
}

@Composable
private fun Bar(value: Float, max: Float, parts: Int, name: String, onChange: (Float) -> Unit) {
    InlineSlider(
        value = value, onValueChange = onChange, steps = parts - 1, valueRange = 0f..max, segmented = false,
        decreaseIcon = { Icon(InlineSliderDefaults.Decrease, "Lower $name") },
        increaseIcon = { Icon(InlineSliderDefaults.Increase, "Raise $name") },
        colors = InlineSliderDefaults.colors(selectedBarColor = Accent),
    )
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(Settings.onStart(ctx)) }
    ListPage("When music starts") {
        OnStart.entries.forEach { option ->
            item {
                ToggleChip(
                    checked = chosen == option,
                    onCheckedChange = { chosen = option; Settings.setOnStart(ctx, option) },
                    label = {
                        Text(
                            when (option) {
                                OnStart.NOTHING -> "Do nothing"
                                OnStart.ICON -> "Icon on watch face"
                                OnStart.OPEN_IF_AWAKE -> "Open if screen is on"
                                OnStart.OPEN -> "Always open"
                            },
                        )
                    },
                    toggleControl = { WearIcon(ToggleChipDefaults.radioIcon(chosen == option), null) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ListPage(title: String, content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState()
    Scaffold(Modifier.background(Color.Black), positionIndicator = { PositionIndicator(state) }) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state) {
            item { ListHeader { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            content()
        }
    }
}

private fun ScalingLazyListScope.rows(
    rows: Rows?, empty: String, retry: () -> Unit, entry: @Composable (Row) -> Unit,
) {
    when {
        rows == null -> item { CircularProgressIndicator(Modifier.padding(16.dp), indicatorColor = Accent) }
        rows.error != null -> {
            item {
                Note(
                    when (rows.error) {
                        "missing" -> "YouTube Music is not installed on the phone"
                        "refused" -> "YouTube Music refused. Open TuneWrist on the phone."
                        "timeout" -> "No answer from YouTube Music"
                        else -> "Phone not connected"
                    },
                )
            }
            item { CompactChip(onClick = retry, label = { Text("Retry") }, colors = ChipDefaults.secondaryChipColors()) }
        }
        rows.rows.isEmpty() -> item { Note(empty) }
        else -> {
            itemsIndexed(rows.rows) { _, row -> entry(row) }
            if (rows.cut) item { Note("Only the first ${rows.rows.size} are shown") }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 20.dp), color = Dim, textAlign = TextAlign.Center)

@Composable
private fun Entry(title: String, subtitle: String, icon: Int? = null, color: Color = Color.White, onClick: () -> Unit) {
    Chip(
        onClick = onClick,
        label = { Text(title, color = color, maxLines = if (subtitle.isEmpty()) 2 else 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = if (subtitle.isEmpty()) null else {
            { Text(subtitle, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        icon = icon?.let { { Icon(painterResource(it), null, Modifier.size(22.dp), tint = Accent) } },
        colors = ChipDefaults.chipColors(backgroundColor = Surface),
        modifier = Modifier.fillMaxWidth(),
    )
}
