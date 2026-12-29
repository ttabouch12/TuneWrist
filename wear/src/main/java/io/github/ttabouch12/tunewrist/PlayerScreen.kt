package io.github.ttabouch12.tunewrist

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlinx.coroutines.delay

val Accent = Color(0xFFFF7A59)
val Dim = Color(0xFFB0B0B0)
val Surface = Color(0xFF1C1C20)

@Composable
fun PlayerScreen(go: (String) -> Unit) {
    val song by Phone.song.collectAsState()
    val offline by Phone.offline.collectAsState()
    val ctx = LocalContext.current

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Progress(song)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Time(song, Modifier.clickable { go("sound") }.padding(horizontal = 16.dp, vertical = 4.dp))
            Text(
                if (song.active) song.title else "Nothing playing",
                Modifier.width(160.dp).basicMarquee(), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, textAlign = TextAlign.Center,
            )
            Text(
                if (offline) "Phone not connected" else song.artist,
                Modifier.width(160.dp), color = if (offline) Accent else Dim, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(R.drawable.ic_prev, "Previous", 44.dp) { Phone.send(ctx, "prev") }
                CoverButton(song) { Phone.send(ctx, if (song.playing) "pause" else "play") }
                IconButton(R.drawable.ic_next, "Next", 44.dp) { Phone.send(ctx, "next") }
            }
            Spacer(Modifier.height(4.dp))
            // YouTube Music's own buttons; they differ per song and show their own state.
            if (song.extras.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                song.extras.take(4).forEach { extra ->
                    Button(
                        { Phone.send(ctx, "action", extra.id) }, Modifier.size(40.dp),
                        colors = ButtonDefaults.buttonColors(Color.Transparent, Color.White),
                    ) {
                        if (extra.icon != null) Icon(extra.icon, extra.name, Modifier.size(22.dp))
                        else Text(extra.name.take(4), fontSize = 10.sp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(R.drawable.ic_library, "Library", 40.dp, Color.Transparent) { go("library") }
                IconButton(R.drawable.ic_queue, "Queue", 40.dp, Color.Transparent) { go("queue") }
                IconButton(R.drawable.ic_volume_up, "Volume and position", 40.dp, Color.Transparent) { go("sound") }
            }
        }
    }
}

/** Play or pause, on top of the album cover. */
@Composable
private fun CoverButton(song: Song, onClick: () -> Unit) {
    val tint = if (song.art != null) Color.White else Color.Black
    Button(onClick, Modifier.size(64.dp), colors = ButtonDefaults.buttonColors(if (song.art != null) Color.Black else Accent, tint)) {
        song.art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.6f) }
        Icon(
            painterResource(if (song.playing) R.drawable.ic_pause else R.drawable.ic_play),
            if (song.playing) "Pause" else "Play", Modifier.size(34.dp),
        )
    }
}

@Composable
private fun IconButton(icon: Int, label: String, size: Dp, color: Color = Surface, onClick: () -> Unit) {
    Button(
        onClick, Modifier.size(size),
        colors = ButtonDefaults.buttonColors(color, Color.White),
    ) { Icon(painterResource(icon), label, Modifier.size(size * 0.52f)) }
}

/** Recomposes once a second while playing, and only where it is read. */
@Composable
fun position(song: Song): Long {
    val now by produceState(song.positionNow(), song) {
        value = song.positionNow()
        while (song.playing) {
            delay(1000)
            value = song.positionNow()
        }
    }
    return now
}

@Composable
private fun Progress(song: Song) {
    val now = position(song)
    CircularProgressIndicator(
        progress = if (song.duration > 0) now.toFloat() / song.duration else 0f,
        modifier = Modifier.fillMaxSize().padding(2.dp), strokeWidth = 4.dp,
        indicatorColor = Accent, trackColor = Color(0x33FFFFFF),
    )
}

@Composable
private fun Time(song: Song, modifier: Modifier) {
    Text("${clock(position(song))} / ${clock(song.duration)}", modifier, color = Dim, fontSize = 12.sp)
}

fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
