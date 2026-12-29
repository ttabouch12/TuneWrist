package io.github.ttabouch12.tunewrist

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private fun text(s: String) = PlainComplicationText.Builder(s).build()

/** What the watch face can show. Updated by [StateService] whenever the song changes. */
abstract class Face : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        Phone.restore(this)
        return data(request.complicationType, Phone.song.value)
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, Song(active = true, title = "Song", artist = "Artist"))

    abstract fun data(type: ComplicationType, song: Song): ComplicationData?

    protected fun open(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    protected fun cover(song: Song): Icon =
        song.cover?.let(Icon::createWithBitmap) ?: Icon.createWithResource(this, R.drawable.frog)

    protected fun line(id: Int) = MonochromaticImage.Builder(Icon.createWithResource(this, id)).build()
}

/** Album cover, tap to open the player. */
class CoverFace : Face() {
    override fun data(type: ComplicationType, song: Song): ComplicationData? = when (type) {
        ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
            SmallImage.Builder(cover(song), SmallImageType.PHOTO).build(), text(song.title.ifEmpty { "TuneWrist" }),
        ).setTapAction(open()).build()
        ComplicationType.PHOTO_IMAGE -> PhotoImageComplicationData.Builder(cover(song), text(song.title.ifEmpty { "TuneWrist" }))
            .setTapAction(open()).build()
        else -> null
    }
}

/** Song and artist, tap to open the player. */
class SongFace : Face() {
    override fun data(type: ComplicationType, song: Song): ComplicationData? {
        val title = if (song.active) song.title else "No music"
        return when (type) {
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text(title), text("$title ${song.artist}"))
                .setTitle(text(song.artist)).setSmallImage(SmallImage.Builder(cover(song), SmallImageType.PHOTO).build())
                .setTapAction(open()).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(title.take(7)), text("$title ${song.artist}"))
                .setMonochromaticImage(line(R.drawable.ic_library)).setTapAction(open()).build()
            else -> null
        }
    }
}

/** Play or pause without opening anything. */
class PlayFace : Face() {
    override fun data(type: ComplicationType, song: Song): ComplicationData? {
        val label = if (song.playing) "Pause" else "Play"
        val icon = if (song.playing) R.drawable.ic_pause else R.drawable.ic_play
        val tap = PendingIntent.getBroadcast(this, 0, Intent(this, Toggle::class.java), PendingIntent.FLAG_IMMUTABLE)
        return when (type) {
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(line(icon), text(label)).setTapAction(tap).build()
            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                SmallImage.Builder(Icon.createWithResource(this, icon), SmallImageType.ICON).build(), text(label),
            ).setTapAction(tap).build()
            else -> null
        }
    }
}

class Toggle : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Phone.restore(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            val sent = Phone.send(context, if (Phone.song.value.playing) "pause" else "play")
            refreshFaces(context) // shows the tap before the phone answers
            sent.join()
            pending.finish()
        }
    }
}
