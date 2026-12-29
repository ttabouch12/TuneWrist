package io.github.ttabouch12.tunewrist

import android.os.SystemClock
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders as L
import androidx.wear.protolayout.ModifiersBuilders as M
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.tiles.EventBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Song title with previous, play/pause and next. */
class PlayerTile : TileService() {
    private val scope = MainScope()
    private val icons = mapOf(
        "prev" to R.drawable.ic_prev, "play" to R.drawable.ic_play, "pause" to R.drawable.ic_pause, "next" to R.drawable.ic_next,
    )

    private var enter: Job? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Wear OS draws the answer to a tap at once, but any other refresh at most every 20 seconds.
     * If that refresh is free, a skip answers at once with the title dimmed and the refresh brings the new song.
     * Otherwise the answer itself waits a moment for the new song, or the old title would stay for up to 20 seconds.
     */
    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<Tile> =
        CallbackToFutureAdapter.getFuture { done ->
            scope.launch {
                val c = applicationContext
                Phone.restore(c)
                val tapped = request.currentState.lastClickableId
                val now = SystemClock.elapsedRealtime()
                var early = false
                when (tapped) {
                    "next", "prev" -> {
                        taps = if (waitingFor == null) 1 else taps + 1
                        waitingFor = Phone.song.value.title
                        Phone.send(c, tapped)
                        early = now - refreshedAt > 20_000
                        if (!early) newSong(1500)
                    }
                    "play", "pause" -> {
                        waitingFor = null
                        Phone.send(c, tapped)
                    }
                    else -> {
                        refreshedAt = now
                        if (waitingFor != null) newSong(4000)
                    }
                }
                if (tapped in icons) Phone.keepOpen(c, "tile")
                done.set(Tile.Builder().setResourcesVersion("1").setFreshnessIntervalMillis(if (early) 1 else 0)
                    .setTileTimeline(Timeline.fromLayoutElement(layout(dim = early))).build())
            }
            "tile"
        }

    /** Waits until another song is known. After several quick taps songs rush by, so it waits for the last one. */
    private suspend fun newSong(limit: Long) {
        val old = waitingFor
        val tap = taps
        withTimeoutOrNull(limit) {
            Phone.song.first { it.title != old || taps != tap }
            while (taps == tap && tap > 1) {
                val seen = Phone.song.value.title
                withTimeoutOrNull(600) { Phone.song.first { it.title != seen } } ?: break
            }
        }
        if (taps == tap) waitingFor = null // otherwise a newer tap takes over
    }

    /** Live updates only while someone looks at the tile, not when it is swiped past. */
    override fun onTileEnterEvent(event: EventBuilders.TileEnterEvent) {
        enter?.cancel()
        enter = scope.launch {
            delay(300)
            Phone.open(applicationContext, "tile")
        }
    }

    override fun onTileLeaveEvent(event: EventBuilders.TileLeaveEvent) {
        enter?.cancel()
        Phone.close(applicationContext, "tile")
    }
    override fun onTileResourcesRequest(request: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { done ->
            val all = ResourceBuilders.Resources.Builder().setVersion("1")
            icons.forEach { (name, id) ->
                all.addIdToImageMapping(name, ResourceBuilders.ImageResource.Builder().setAndroidResourceByResId(
                    ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(id).build()).build())
            }
            done.set(all.build())
            "resources"
        }

    private fun layout(dim: Boolean): L.LayoutElement {
        val song = Phone.song.value
        val open = M.Clickable.Builder().setId("open").setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(MainActivity::class.java.name).build(),
        ).build()).build()
        return L.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(M.Modifiers.Builder().setClickable(open).build())
            .addContent(
                L.Column.Builder().setWidth(expand())
                    .addContent(text(if (song.active) song.title else "Nothing playing", 17f, if (dim) 0xFF707070.toInt() else 0xFFFFFFFF.toInt(), 2))
                    .addContent(text(song.artist, 13f, if (dim) 0xFF505050.toInt() else 0xFFB0B0B0.toInt(), 1))
                    .addContent(L.Spacer.Builder().setHeight(dp(14f)).build())
                    .addContent(
                        L.Row.Builder().setVerticalAlignment(L.VERTICAL_ALIGN_CENTER)
                            .addContent(button("prev", "Previous", 46f, 0xFF1C1C20.toInt()))
                            .addContent(L.Spacer.Builder().setWidth(dp(8f)).build())
                            .addContent(
                                if (song.playing) button("pause", "Pause", 60f, 0xFFB5462B.toInt())
                                else button("play", "Play", 60f, 0xFFB5462B.toInt()),
                            )
                            .addContent(L.Spacer.Builder().setWidth(dp(8f)).build())
                            .addContent(button("next", "Next", 46f, 0xFF1C1C20.toInt()))
                            .build(),
                    ).build(),
            ).build()
    }

    private fun text(s: String, size: Float, color: Int, lines: Int) = L.Text.Builder()
        .setText(s).setMaxLines(lines).setOverflow(L.TEXT_OVERFLOW_ELLIPSIZE)
        .setFontStyle(L.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).build())
        .setModifiers(M.Modifiers.Builder().setPadding(M.Padding.Builder().setStart(dp(28f)).setEnd(dp(28f)).build()).build())
        .build()

    private fun button(id: String, label: String, size: Float, color: Int) = L.Box.Builder()
        .setWidth(dp(size)).setHeight(dp(size))
        .setModifiers(
            M.Modifiers.Builder()
                .setClickable(M.Clickable.Builder().setId(id).setOnClick(ActionBuilders.LoadAction.Builder().build()).build())
                .setSemantics(M.Semantics.Builder().setContentDescription(label).build())
                .setBackground(M.Background.Builder().setColor(argb(color))
                    .setCorner(M.Corner.Builder().setRadius(dp(size / 2)).build()).build())
                .build(),
        )
        .addContent(L.Image.Builder().setResourceId(id).setWidth(dp(size * 0.5f)).setHeight(dp(size * 0.5f)).build())
        .build()

    // Wear OS destroys the service after a few seconds even while the tile is on screen, so this lives outside it.
    private companion object {
        /** The song shown when next or previous was tapped, until another one arrives. */
        var waitingFor: String? = null
        var taps = 0
        /** After a restart the last refresh is unknown, so assume it was just now. */
        var refreshedAt = SystemClock.elapsedRealtime()
    }
}