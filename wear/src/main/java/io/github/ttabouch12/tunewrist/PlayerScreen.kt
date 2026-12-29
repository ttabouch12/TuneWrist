package io.github.ttabouch12.tunewrist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Dim = Color(0xFFB0B0B0)
val Surface = Color(0xFF1C1C20)

@Composable
fun PlayerScreen(go: (String) -> Unit) {
    val song by Phone.song.collectAsState()
    val offline by Phone.offline.collectAsState()
    val ctx = LocalContext.current
    /** Counts volume presses; the cover shows the level after each. */
    var presses by remember { mutableIntStateOf(0) }
    val volume = { step: Int ->
        Phone.volume(ctx, step)
        presses++
    }

    Box(Modifier.fillMaxSize().background(Look.background(song)), contentAlignment = Alignment.Center) {
        if (Look.backdrop == Backdrop.COVER) song.coverImage?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.22f)
        }
        Ring(song)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Time(song, Modifier.clip(CircleShape).clickable { go("seek") }.padding(horizontal = 18.dp, vertical = 5.dp))
            Text(
                if (song.active) song.title else "Nothing playing",
                // Two passes, then still: endless scrolling text costs battery.
                Modifier.width(156.dp).clickable(onClickLabel = "Library") { go("library") }.basicMarquee(iterations = 2),
                fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center,
            )
            Text(
                if (offline) "Phone not connected" else song.artist, Modifier.width(156.dp),
                color = if (offline) Look.accentFor(song) else Dim, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    RoundButton(R.drawable.ic_prev, "Previous") { Phone.send(ctx, "prev") }
                    RoundButton(R.drawable.ic_volume_down, "Volume down", repeats = true) { volume(-1) }
                }
                Cover(song, presses) { Phone.send(ctx, if (song.playing) "pause" else "play") }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    RoundButton(R.drawable.ic_next, "Next") { Phone.send(ctx, "next") }
                    RoundButton(R.drawable.ic_volume_up, "Volume up", repeats = true) { volume(1) }
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(Modifier.height(40.dp)) { Look.shown.forEach { CustomButton(it, song, go) } }
        }
    }
}

/** Play or pause on top of the cover. After a volume press it fills up to the new level for a moment. */
@Composable
private fun Cover(song: Song, presses: Int, onClick: () -> Unit) {
    val accent = Look.accentFor(song)
    val level = remember { Animatable(song.volume.toFloat() / song.volumeMax) }
    val shown = remember { Animatable(0f) }
    // Both values are read only while drawing, so the animation never rebuilds the screen.
    LaunchedEffect(song.volume, song.volumeMax) {
        level.animateTo(song.volume.toFloat() / song.volumeMax, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
    }
    LaunchedEffect(presses) {
        if (presses == 0) return@LaunchedEffect
        shown.animateTo(1f, tween(90))
        delay(1100)
        shown.animateTo(0f, tween(260))
    }
    Box(
        Modifier.size(91.dp).clip(CircleShape).background(if (song.cover == null) accent else Color.Black).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        song.coverImage?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.5f) }
        Icon(
            painterResource(if (song.playing) R.drawable.ic_pause else R.drawable.ic_play), if (song.playing) "Pause" else "Play",
            Modifier.size(42.dp).graphicsLayer { alpha = 1f - shown.value },
            tint = if (song.cover == null) Color.Black else Color.White,
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.drawBehind {
                drawRect(Color(0xB3000000))
                val h = size.height * level.value
                drawRect(accent, Offset(0f, size.height - h), Size(size.width, h))
            },
            contentAlignment = Alignment.Center,
        ) {
            Text("${song.volume}", fontSize = 28.sp, fontWeight = FontWeight.Bold,
                color = if (song.volume * 2 > song.volumeMax && accent.luminance() > 0.35f) Color.Black else Color.White)
        }
    }
}

/** Reacts on touch down, not on release. With [repeats], holding it keeps going. */
@Composable
private fun RoundButton(icon: Int, label: String, repeats: Boolean = false, onPress: () -> Unit) {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    Box(
        Modifier.size(43.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .background(Surface, CircleShape)
            .semantics { contentDescription = label; onClick { onPress(); true } }
            .pointerInput(repeats) {
                awaitEachGesture {
                    awaitFirstDown()
                    var held: Job? = null
                    scope.launch { scale.animateTo(0.86f, tween(60)) }
                    if (repeats) {
                        onPress()
                        held = scope.launch {
                            delay(380)
                            while (true) { onPress(); delay(90) }
                        }
                    }
                    val up = waitForUpOrCancellation()
                    held?.cancel()
                    scope.launch { scale.animateTo(1f, spring(0.45f, Spring.StiffnessMedium)) }
                    if (!repeats && up != null) onPress()
                }
            },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(23.dp)) }
}

@Composable
private fun CustomButton(id: String, song: Song, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val extra = song.extras.firstOrNull { it.id == id }
    val picture = when (id) {
        "library" -> R.drawable.ic_library
        "queue" -> R.drawable.ic_queue
        "settings" -> R.drawable.ic_settings
        else -> null
    }
    if (picture == null && extra == null) return // YouTube Music does not offer it for this song
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable { if (extra != null) Phone.send(ctx, "action", id) else go(id) },
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) Icon(painterResource(picture), Look.buttons[id], Modifier.size(23.dp))
        else Phone.icon(extra!!.icon)?.let { Icon(it, extra.name, Modifier.size(23.dp)) }
            ?: Text(extra.name.take(4), fontSize = 10.sp)
    }
}

/** Ticks once a second while playing. Read it as late as possible: each read repeats every second. */
@Composable
fun position(song: Song): State<Long> = produceState(song.positionNow(), song) {
    value = song.positionNow()
    while (song.playing) {
        delay(1000)
        value = song.positionNow()
    }
}

@Composable
private fun Ring(song: Song) {
    val now = position(song)
    val colour = Look.seekFor(song)
    Box(Modifier.fillMaxSize().padding(4.dp).drawWithContent {
        val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
        drawArc(Color(0x2EFFFFFF), 0f, 360f, false, style = line)
        if (song.duration > 0) drawArc(colour, -90f, 360f * now.value / song.duration, false, style = line)
    })
}

@Composable
private fun Time(song: Song, modifier: Modifier) =
    Text("${clock(position(song).value)} / ${clock(song.duration)}", modifier, color = Dim, fontSize = 12.sp)

fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
