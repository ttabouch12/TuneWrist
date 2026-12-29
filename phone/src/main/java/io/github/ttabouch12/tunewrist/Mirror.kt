package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.io.ByteArrayOutputStream

/**
 * Between two songs YouTube Music reports "paused at 0:00" for about a second. While [holding], that still counts
 * as playing. A real pause has a position and shows at once.
 */
internal fun looksPlaying(state: Int, position: Long, duration: Long, holding: Boolean): Boolean = when (state) {
    PlaybackStateCompat.STATE_PLAYING, PlaybackStateCompat.STATE_BUFFERING, PlaybackStateCompat.STATE_CONNECTING,
    PlaybackStateCompat.STATE_FAST_FORWARDING, PlaybackStateCompat.STATE_REWINDING,
    PlaybackStateCompat.STATE_SKIPPING_TO_NEXT, PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM -> true
    PlaybackStateCompat.STATE_PAUSED -> holding && (position <= 0 || duration > 0 && position > duration - 1500)
    else -> holding
}

/**
 * Copies the player's state to the watch. Main thread only.
 *
 * Three separate items, so a slow one never holds up the song title:
 * "/state" (small), "/art" (the cover) and "/icons" (YouTube Music's own button pictures).
 * While the watch app is open the state also goes out as a message, which is the fastest path.
 */
object Mirror {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }

    /** The running player, or null. */
    var session: MediaControllerCompat? = null
        private set

    /** The watch, while its app is on screen. */
    var watch: String? = null
        private set

    private var saved: DataMap? = null
    private var cover: ByteArray? = null
    private var savedCover: ByteArray? = null
    private val icons = DataMap()

    private const val HOLD_MS = 2500L
    private var jumpedAt = -HOLD_MS
    private var pausedAt = -HOLD_MS

    /** The watch asked for another song: the pause that follows is not a real one. */
    fun jumping() { jumpedAt = SystemClock.elapsedRealtime() }

    /** The watch asked to pause: believe the next pause at once. */
    fun pausing() {
        jumpedAt = -HOLD_MS
        pausedAt = SystemClock.elapsedRealtime()
    }

    private fun playing(state: PlaybackStateCompat, holding: Boolean) = looksPlaying(
        state.state, state.position, session?.metadata?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0, holding,
    )

    private val publish = Runnable { publishNow() }
    private fun soon() {
        main.removeCallbacks(publish)
        main.postDelayed(publish, 40) // YouTube Music reports one change in several pieces
    }

    private val callback = object : MediaControllerCompat.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
            val now = SystemClock.elapsedRealtime()
            if (state != null && saved?.getBoolean("playing") == true && now - pausedAt > HOLD_MS &&
                !playing(state, false) && playing(state, true)
            ) jumpedAt = now
            soon()
        }
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            cover = coverOf(metadata)
            soon()
        }
        override fun onSessionDestroyed() = follow(app, null)
    }

    private val volumeChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = soon()
    }

    fun follow(c: Context, new: MediaControllerCompat?) {
        app = c.applicationContext
        if (new != null && new.sessionToken.token == session?.sessionToken?.token) return
        session?.unregisterCallback(callback)
        session = new
        new?.registerCallback(callback, main)
        cover = coverOf(new?.metadata)
        soon()
    }

    /** The watch app came on screen ([node]) or left it (null). */
    fun watching(c: Context, node: String?) {
        app = c.applicationContext
        if (watch == null && node != null) {
            ContextCompat.registerReceiver(
                app, volumeChanged, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED,
            )
        } else if (watch != null && node == null) {
            app.unregisterReceiver(volumeChanged)
        }
        watch = node
        if (node != null) publishNow()
    }

    private fun publishNow() {
        val p = session
        val state = p?.playbackState
        val meta = p?.metadata
        val held = jumpedAt + HOLD_MS - SystemClock.elapsedRealtime()
        val moving = state != null && playing(state, false)
        val playing = moving || state != null && playing(state, held > 0)
        if (playing && !moving) main.postDelayed(publish, held + 10) // look again when the hold is over
        val data = Wearable.getDataClient(app)

        val map = DataMap().apply {
            putBoolean("active", meta != null)
            putBoolean("playing", playing)
            putString("title", meta?.description?.title?.toString().orEmpty())
            putString("artist", meta?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)
                ?: meta?.description?.subtitle?.toString().orEmpty())
            putLong("duration", meta?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0)
            putInt("cover", cover.contentHashCode())
            putDataMapArrayList("actions", ArrayList(state?.customActions.orEmpty().map { a ->
                addIcon(p!!.packageName, a.icon)
                DataMap().apply {
                    putString("id", a.action)
                    putString("name", a.name.toString())
                    putInt("icon", a.icon)
                }
            }))
        }
        // Stored on the watch for the tile, the watch face and the next app start: only real changes.
        if (map != saved) {
            saved = map
            data.putDataItem(PutDataMapRequest.create("/state").apply {
                dataMap.putAll(map)
                dataMap.putLong("sent", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent())
        }
        watch?.let { node ->
            val live = DataMap().apply {
                putAll(map)
                val moved = if (moving) (SystemClock.elapsedRealtime() - state!!.lastPositionUpdateTime) * state.playbackSpeed else 0f
                putLong("pos", (state?.position ?: 0) + moved.toLong())
                putLong("sent", System.currentTimeMillis())
                putInt("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                putInt("volumeMax", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            }
            Wearable.getMessageClient(app).sendMessage(node, "/now", live.toByteArray())
        }
        val c = cover
        if (c != null && !c.contentEquals(savedCover)) {
            savedCover = c
            data.putDataItem(PutDataMapRequest.create("/art").apply { dataMap.putByteArray("jpeg", c) }.asPutDataRequest().setUrgent())
        }
    }

    /** Small enough to travel inside the data item: separate files take seconds over Bluetooth. */
    private fun coverOf(meta: MediaMetadataCompat?): ByteArray? {
        val b = meta?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadataCompat.METADATA_KEY_ART)
            ?: meta?.description?.iconBitmap ?: return null
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return bytes(Bitmap.createScaledBitmap(square, 240, 240, true), Bitmap.CompressFormat.JPEG)
    }

    /** YouTube Music's own icons, so they always match its state (shuffle on, liked...). Each is sent once. */
    private fun addIcon(pkg: String, id: Int) {
        val key = id.toString()
        if (icons.containsKey(key)) return
        val png = runCatching {
            val d = app.createPackageContext(pkg, 0).getDrawable(id)!!.mutate()
            d.setTint(-1)
            bytes(d.toBitmap(64, 64), Bitmap.CompressFormat.PNG)
        }.getOrNull() ?: return
        icons.putByteArray(key, png)
        Wearable.getDataClient(app)
            .putDataItem(PutDataMapRequest.create("/icons").apply { dataMap.putAll(icons) }.asPutDataRequest().setUrgent())
    }

    private fun bytes(b: Bitmap, format: Bitmap.CompressFormat) =
        ByteArrayOutputStream().also { b.compress(format, 78, it) }.toByteArray()
}
