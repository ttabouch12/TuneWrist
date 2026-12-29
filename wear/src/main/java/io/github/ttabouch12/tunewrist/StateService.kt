package io.github.ttabouch12.tunewrist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** What the watch does when music starts on the phone. The order is the order in settings. */
enum class OnStart { NOTHING, ICON, OPEN_IF_AWAKE, OPEN }

object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun onStart(c: Context) = OnStart.entries[prefs(c).getInt("onStart", OnStart.ICON.ordinal)]
    fun setOnStart(c: Context, v: OnStart) = prefs(c).edit().putInt("onStart", v.ordinal).apply()

    /** Remembered on disk because Android may stop the app between two songs. */
    fun wasPlaying(c: Context) = prefs(c).getBoolean("playing", false)
    fun setWasPlaying(c: Context, v: Boolean) = prefs(c).edit().putBoolean("playing", v).apply()
}

/** Asks the watch face to fetch the song again. */
fun refreshFaces(c: Context) {
    for (source in arrayOf(CoverFace::class.java, SongFace::class.java, PlayFace::class.java)) {
        ComplicationDataSourceUpdateRequester.create(c, ComponentName(c, source)).requestUpdateAll()
    }
}

/** Woken by the system each time the phone sends a new state. */
class StateService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) if (event.type == DataEvent.TYPE_CHANGED) {
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            Phone.received(applicationContext, event.dataItem.uri.path!!.drop(1), map, map.getLong("sent"))
        }
        TileService.getUpdater(this).requestUpdate(PlayerTile::class.java)
        refreshFaces(this)
        val playing = Phone.song.value.playing
        val started = playing && !Settings.wasPlaying(this)
        Settings.setWasPlaying(this, playing)
        val mode = Settings.onStart(this)
        val awake = getSystemService(PowerManager::class.java).isInteractive
        if (started && !Phone.visible && (mode == OnStart.OPEN || mode == OnStart.OPEN_IF_AWAKE && awake)) {
            Phone.send(this, "open")
        }
        icon(mode == OnStart.ICON && playing)
    }

    /** The small icon on the watch face, there while music plays. */
    private fun icon(show: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        if (!show) return manager.cancel(1)
        manager.createNotificationChannel(NotificationChannel("playing", "Now playing", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val song = Phone.song.value
        val notification = NotificationCompat.Builder(this, "playing")
            .setSmallIcon(R.drawable.ic_library)
            .setContentTitle(song.title)
            .setContentText(song.artist)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        OngoingActivity.Builder(applicationContext, 1, notification)
            .setStaticIcon(R.drawable.ic_library)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(song.title.ifEmpty { "Playing" }).build())
            .build().apply(applicationContext)
        manager.notify(1, notification.build())
    }
}
