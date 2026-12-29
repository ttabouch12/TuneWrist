package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Follows YouTube Music's player and mirrors it to the watch as the "/state" data item.
 * It is a notification listener only because Android requires that to see other apps' players;
 * it never reads notifications.
 */
class PlaybackWatcher : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val me by lazy { ComponentName(this, PlaybackWatcher::class.java) }

    private var art: Asset? = null
    private val icons = HashMap<Int, ByteArray?>()
    private var sent: DataMap? = null
    private var sentPos = 0L
    private var sentAt = 0L

    private val publish = Runnable { publishNow() }
    private fun publishSoon() {
        main.removeCallbacks(publish)
        main.postDelayed(publish, 120)
    }

    private val callback = object : MediaControllerCompat.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) = publishSoon()
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            art = artOf(metadata)
            publishSoon()
        }
        override fun onSessionDestroyed() = follow(null)
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it) }

    private val volumeChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = publishSoon()
    }

    override fun onListenerConnected() {
        sessions.addOnActiveSessionsChangedListener(sessionsChanged, me, main)
        ContextCompat.registerReceiver(
            this, volumeChanged, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED,
        )
        follow(sessions.getActiveSessions(me))
    }

    override fun onListenerDisconnected() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        runCatching { unregisterReceiver(volumeChanged) }
        main.removeCallbacks(publish)
        Music.session?.unregisterCallback(callback)
        Music.session = null
    }

    private fun follow(all: List<MediaController>?) {
        val pkg = Music.service(this)?.packageName
        val token = all?.firstOrNull { it.packageName == pkg }?.sessionToken
        if (token != null && token == Music.session?.sessionToken?.token) return
        Music.session?.unregisterCallback(callback)
        Music.session = token?.let { MediaControllerCompat(this, MediaSessionCompat.Token.fromToken(it)) }
            ?.also { it.registerCallback(callback, main) }
        art = artOf(Music.session?.metadata)
        icons.clear()
        publishSoon()
    }

    private fun publishNow() {
        val p = Music.session
        val state = p?.playbackState
        val meta = p?.metadata
        val playing = state?.state == PlaybackStateCompat.STATE_PLAYING || state?.state == PlaybackStateCompat.STATE_BUFFERING
        val now = SystemClock.elapsedRealtime()
        val pos = if (state == null) 0 else
            state.position + if (playing) ((now - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else 0

        val map = DataMap().apply {
            putBoolean("active", p != null && meta != null)
            putBoolean("playing", playing)
            putString("title", meta?.description?.title?.toString().orEmpty())
            putString("artist", meta?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)
                ?: meta?.description?.subtitle?.toString().orEmpty())
            putLong("duration", meta?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0)
            putInt("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
            putInt("volumeMax", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            putDataMapArrayList("actions", ArrayList(state?.customActions.orEmpty().map { a ->
                DataMap().apply {
                    putString("id", a.action)
                    putString("name", a.name.toString())
                    icon(p!!.packageName, a.icon)?.let { putByteArray("icon", it) }
                }
            }))
            art?.let { putAsset("art", it) }
        }
        // The watch moves the progress ring itself; only a jump is worth a radio message.
        val expected = sentPos + if (playing) now - sentAt else 0
        if (map == sent && abs(expected - pos) < 1500) return
        sent = map
        sentPos = pos
        sentAt = now
        val request = PutDataMapRequest.create("/state")
        request.dataMap.putAll(map)
        request.dataMap.putLong("pos", pos)
        // shortcut: assumes phone and watch clocks agree, they sync over Bluetooth
        request.dataMap.putLong("at", System.currentTimeMillis())
        Wearable.getDataClient(this).putDataItem(request.asPutDataRequest().setUrgent())
    }

    private fun artOf(meta: MediaMetadataCompat?): Asset? {
        val b = meta?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadataCompat.METADATA_KEY_ART)
            ?: meta?.description?.iconBitmap ?: return null
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return Asset.createFromBytes(bytes(Bitmap.createScaledBitmap(square, 320, 320, true), Bitmap.CompressFormat.JPEG))
    }

    /** The button icons belong to YouTube Music, so they always match its state (liked, shuffle on...). */
    private fun icon(pkg: String, id: Int): ByteArray? = icons.getOrPut(id) {
        runCatching {
            val d = createPackageContext(pkg, 0).getDrawable(id)!!.mutate()
            d.setTint(-1)
            bytes(d.toBitmap(64, 64), Bitmap.CompressFormat.PNG)
        }.getOrNull()
    }

    private fun bytes(b: Bitmap, format: Bitmap.CompressFormat) =
        ByteArrayOutputStream().also { b.compress(format, 85, it) }.toByteArray()
}
