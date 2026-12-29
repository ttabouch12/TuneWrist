package io.github.ttabouch12.tunewrist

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
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Song title with previous, play/pause and next. */
class PlayerTile : TileService() {
    private val scope = MainScope()
    private val icons = mapOf(
        "prev" to R.drawable.ic_prev, "play" to R.drawable.ic_play, "pause" to R.drawable.ic_pause, "next" to R.drawable.ic_next,
    )

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<Tile> =
        CallbackToFutureAdapter.getFuture { done ->
            scope.launch {
                val tapped = request.currentState.lastClickableId
                Phone.restore(this@PlayerTile)
                if (tapped in icons) {
                    val before = Phone.song.value.title
                    Phone.send(this@PlayerTile, tapped)
                    // The system redraws tiles only every 20 seconds or so, so answer this tap with the new song.
                    if (tapped == "next" || tapped == "prev") withTimeoutOrNull(1800) { Phone.song.first { it.title != before } }
                }
                done.set(Tile.Builder().setResourcesVersion("1").setTileTimeline(Timeline.fromLayoutElement(layout())).build())
            }
            "tile"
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

    private fun layout(): L.LayoutElement {
        val song = Phone.song.value
        val open = M.Clickable.Builder().setId("open").setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(MainActivity::class.java.name).build(),
        ).build()).build()
        return L.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(M.Modifiers.Builder().setClickable(open).build())
            .addContent(
                L.Column.Builder().setWidth(expand())
                    .addContent(text(if (song.active) song.title else "Nothing playing", 17f, 0xFFFFFFFF.toInt(), 2))
                    .addContent(text(song.artist, 13f, 0xFFB0B0B0.toInt(), 1))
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
}
