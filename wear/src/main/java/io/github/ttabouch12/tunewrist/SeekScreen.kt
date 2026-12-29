package io.github.ttabouch12.tunewrist

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Text

/** A big bar: touch it anywhere and slide. The song jumps when the finger lifts. */
@Composable
fun SeekScreen() {
    val ctx = LocalContext.current
    val song by Phone.song.collectAsState()
    val duration by rememberUpdatedState(song.duration)
    val now by position(song)
    var finger by remember { mutableStateOf<Float?>(null) }
    val part = finger ?: if (song.duration > 0) now.toFloat() / song.duration else 0f
    val colour = Look.seekFor(song)
    val jump = { to: Long -> Phone.send(ctx, "seek", to.coerceIn(0, duration).toString()); Unit }

    Column(
        Modifier.fillMaxSize().background(Look.background(song)),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(clock((part * song.duration).toLong()), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier.width(196.dp).height(58.dp).clip(CircleShape)
                .semantics {
                    contentDescription = "Song position"
                    progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
                    setProgress { jump((it * duration).toLong()); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        // Claiming the touch at once keeps the swipe-back gesture from stealing it.
                        val down = awaitFirstDown().also { it.consume() }
                        finger = (down.position.x / size.width).coerceIn(0f, 1f)
                        horizontalDrag(down.id) {
                            it.consume()
                            finger = (it.position.x / size.width).coerceIn(0f, 1f)
                        }
                        finger?.let { jump((it * duration).toLong()) }
                        finger = null
                    }
                }
                .drawBehind {
                    drawRect(Surface)
                    drawRect(colour, size = Size(size.width * part, size.height))
                },
        )
        Text(clock(song.duration), color = Dim, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, by) in listOf("\u2212 10 s" to -10_000L, "+ 10 s" to 10_000L)) CompactChip(
                onClick = { jump(song.positionNow() + by) }, label = { Text(label) }, colors = ChipDefaults.secondaryChipColors(),
            )
        }
    }
}
