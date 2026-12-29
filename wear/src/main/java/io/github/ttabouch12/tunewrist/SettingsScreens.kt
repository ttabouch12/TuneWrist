package io.github.ttabouch12.tunewrist

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.compose.ui.res.painterResource
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.Text
import androidx.wear.remote.interactions.RemoteActivityHelper

private fun colourName(v: Int, zero: String) = if (v == 0) zero else Look.colours.firstOrNull { it.second == v }?.first.orEmpty()

private fun openPhoneSetup(ctx: Context) {
    RemoteActivityHelper(ctx).startRemoteActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse("tunewrist://setup")).addCategory(Intent.CATEGORY_BROWSABLE),
    )
}

@Composable
fun SettingsScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    ListPage("Settings") {
        item {
            Entry("Player buttons", Look.shown.joinToString(", ") { Look.buttons[it].orEmpty() }) { go("buttons") }
        }
        item {
            Entry("Colour", colourName(Look.accent, "From album cover")) { go("colour") }
        }
        item {
            Entry("Seek bar colour", colourName(Look.seek, "Same as theme")) { go("seekcolour") }
        }
        item { Entry("Background", Look.backdrop.label) { go("backdrop") } }
        item { Entry("When music starts", onStartLabel(Settings.onStart(ctx))) { go("start") } }
        item { Entry("Phone setup", "Opens on the phone") { openPhoneSetup(ctx) } }
    }
}

private fun onStartLabel(v: OnStart) = when (v) {
    OnStart.NOTHING -> "Do nothing"
    OnStart.ICON -> "Icon on watch face"
    OnStart.OPEN_IF_AWAKE -> "Open if screen is on"
    OnStart.OPEN -> "Always open"
}

@Composable
fun ButtonsScreen() {
    val ctx = LocalContext.current
    ListPage("Player buttons") {
        Look.shown.forEachIndexed { index, id ->
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = {
                            val list = Look.shown.toMutableList()
                            list.add(index - 1, list.removeAt(index))
                            Look.setShown(ctx, list)
                        },
                        enabled = index > 0,
                        modifier = Modifier.size(40.dp),
                        colors = ButtonDefaults.buttonColors(backgroundColor = Surface),
                    ) { Icon(painterResource(R.drawable.ic_play), "Move up", Modifier.size(20.dp).rotate(-90f)) }
                    Chip(
                        onClick = { Look.setShown(ctx, Look.shown.filterNot { it == id }) },
                        label = { Text(Look.buttons[id].orEmpty()) },
                        secondaryLabel = { Text("Tap to remove") },
                        colors = ChipDefaults.chipColors(backgroundColor = Surface),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item { ListHeader { Text("Add") } }
        val free = Look.buttons.keys.filterNot { it in Look.shown }
        if (free.isEmpty()) item { Entry("No buttons left to add", "") {} }
        else if (Look.shown.size >= Look.MAX_BUTTONS) item {
            Text("Remove one first: ${Look.MAX_BUTTONS} fit", Modifier.padding(horizontal = 20.dp), color = Dim, textAlign = TextAlign.Center)
        } else free.forEach { id ->
            item { Entry("+ " + Look.buttons[id], "") { Look.setShown(ctx, Look.shown + id) } }
        }
    }
}

@Composable
private fun ColourEntry(name: String, colour: Color?, chosen: Boolean, onClick: () -> Unit) {
    Chip(
        onClick = onClick,
        label = { Text(name) },
        secondaryLabel = if (chosen) { { Text("Selected") } } else null,
        icon = { Box(Modifier.size(22.dp).background(colour ?: Dim, CircleShape)) },
        colors = ChipDefaults.chipColors(backgroundColor = Surface),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun ColourScreen(seekBar: Boolean) {
    val ctx = LocalContext.current
    val current = if (seekBar) Look.seek else Look.accent
    val zero = if (seekBar) "Same as theme" else "From album cover"
    ListPage(if (seekBar) "Seek bar colour" else "Colour") {
        item { ColourEntry(zero, null, current == 0) { if (seekBar) Look.setSeek(ctx, 0) else Look.setAccent(ctx, 0) } }
        Look.colours.forEach { (name, v) ->
            item { ColourEntry(name, Color(v), current == v) { if (seekBar) Look.setSeek(ctx, v) else Look.setAccent(ctx, v) } }
        }
    }
}

@Composable
fun BackdropScreen() {
    val ctx = LocalContext.current
    ListPage("Background") {
        Backdrop.entries.forEach { b ->
            item { Entry(b.label, if (b == Look.backdrop) "Selected" else "") { Look.setBackdrop(ctx, b) } }
        }
    }
}

@Composable
fun StartScreen() {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(Settings.onStart(ctx)) }
    ListPage("When music starts") {
        OnStart.entries.forEach { mode ->
            item { Entry(onStartLabel(mode), if (mode == chosen) "Selected" else "") { Settings.setOnStart(ctx, mode); chosen = mode } }
        }
    }
}