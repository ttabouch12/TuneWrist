package io.github.ttabouch12.tunewrist

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** Talks to the YouTube Music app the way Android Auto does. Main thread only. */
object Music {
    private const val STOCK = "com.google.android.apps.youtube.music"
    private const val IDLE_MS = 60_000L
    private const val OPEN_MS = 600_000L
    private val JUMPS = setOf("next", "prev", "queue", "item")
    private const val MAX_REPLY = 90_000
    private val STARTED = setOf(PlaybackStateCompat.STATE_PLAYING, PlaybackStateCompat.STATE_BUFFERING)

    private val main = Handler(Looper.getMainLooper())
    private var browser: MediaBrowserCompat? = null
    private var connecting: CompletableDeferred<Boolean>? = null
    private val dropConnection = Runnable {
        browser?.disconnect()
        browser = null
        Mirror.watch?.let { Mirror.watching(appContext, null) }
        if (borrowed) Mirror.follow(appContext, null)
        borrowed = false
    }
    private lateinit var appContext: Context

    /** Set while the player is known only through [browser], so it must go when the connection goes. */
    var borrowed = false

    /** The patched YouTube Music if there is one, otherwise the original. */
    fun service(c: Context): ComponentName? =
        c.packageManager.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
            .map { it.serviceInfo }
            .filter { it.packageName.endsWith(".youtube.music") }
            .minByOrNull { it.packageName == STOCK }
            ?.let { ComponentName(it.packageName, it.name) }

    /** Null when YouTube Music is missing or refuses us. The link closes when it has not been used for a while. */
    suspend fun browser(c: Context): MediaBrowserCompat? {
        appContext = c.applicationContext
        keepAlive()
        browser?.takeIf { it.isConnected }?.let { return it }
        connecting?.let { return if (it.await()) browser else null }
        val service = service(c) ?: return null
        val done = CompletableDeferred<Boolean>()
        connecting = done
        browser?.disconnect()
        val new = MediaBrowserCompat(c.applicationContext, service, object : MediaBrowserCompat.ConnectionCallback() {
            override fun onConnected() { done.complete(true) }
            override fun onConnectionFailed() { done.complete(false) }
            override fun onConnectionSuspended() { done.complete(false) }
        }, null)
        browser = new
        new.connect()
        val ok = withTimeoutOrNull(10_000) { done.await() } ?: false
        done.complete(ok)
        connecting = null
        if (!ok) {
            new.disconnect()
            browser = null
        }
        return browser
    }

    private fun keepAlive() {
        main.removeCallbacks(dropConnection)
        main.postDelayed(dropConnection, if (Mirror.watch != null) OPEN_MS else IDLE_MS)
    }

    /** The watch app is on screen: get YouTube Music ready and send live updates. */
    suspend fun open(c: Context, node: String) {
        Mirror.watching(c, node)
        browser(c)
        player(c)
    }

    fun close(c: Context) {
        Mirror.watching(c, null)
        keepAlive()
    }

    /** The running player, or YouTube Music started in the background. */
    suspend fun player(c: Context): MediaControllerCompat? {
        Mirror.session?.let { return it }
        val b = browser(c) ?: return null
        borrowed = true
        Mirror.follow(c, MediaControllerCompat(c.applicationContext, b.sessionToken))
        return Mirror.session
    }

    /** Null means YouTube Music gave no answer. */
    suspend fun children(c: Context, parent: String): List<MediaBrowserCompat.MediaItem>? {
        val b = browser(c) ?: return null
        val id = parent.ifEmpty { b.root }
        val answer = CompletableDeferred<List<MediaBrowserCompat.MediaItem>?>()
        val callback = object : MediaBrowserCompat.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowserCompat.MediaItem>) {
                answer.complete(children)
            }
            override fun onError(parentId: String) { answer.complete(null) }
        }
        b.subscribe(id, callback)
        val items = withTimeoutOrNull(15_000) { answer.await() }
        if (b.isConnected) b.unsubscribe(id, callback)
        return items
    }

    /** Lists for the watch: "/list/browse" (payload = folder id, empty for the top) and "/list/queue". */
    suspend fun list(c: Context, path: String, arg: String): ByteArray {
        if (path == "/list/queue") {
            val queue = player(c)?.queue.orEmpty()
            val active = Mirror.session?.playbackState?.activeQueueItemId ?: -1
            // Start just before the current song: long queues do not fit in one message.
            val from = (queue.indexOfFirst { it.queueId == active } - 3).coerceAtLeast(0)
            return pack(queue.drop(from).map {
                row(it.queueId.toString(), it.description.title, it.description.subtitle, folder = false, play = true)
                    .put("on", it.queueId == active)
            })
        }
        if (service(c) == null) return error("missing")
        if (browser(c) == null) return error("refused")
        var items = children(c, arg) ?: return error("timeout")
        // Morphe puts everything behind "Home" and "Library"; opening Library here saves a tap.
        items.firstOrNull { it.mediaId == "morphe:aa:library" }?.let { library ->
            items = children(c, library.mediaId!!).orEmpty().ifEmpty { listOf(library) } + (items - library)
        }
        return pack(items.mapNotNull { item ->
            item.mediaId?.let { row(it, item.description.title, item.description.subtitle, item.isBrowsable, item.isPlayable) }
        })
    }

    suspend fun command(c: Context, name: String, arg: String) {
        if (name == "play") return play(c)
        if (name in JUMPS) Mirror.jumping()
        if (name == "pause") Mirror.pausing()
        val t = player(c)?.transportControls ?: return
        when (name) {
            "pause" -> t.pause()
            "next" -> t.skipToNext()
            "prev" -> t.skipToPrevious()
            "seek" -> arg.toLongOrNull()?.let(t::seekTo)
            "queue" -> arg.toLongOrNull()?.let(t::skipToQueueItem)
            "item" -> t.playFromMediaId(arg, Bundle.EMPTY)
            "action" -> t.sendCustomAction(arg, null)
        }
    }

    /** YouTube Music ignores play() when it has been idle, but reacts to a headset's play button. */
    private suspend fun play(c: Context) {
        player(c)?.transportControls?.play()
        repeat(6) {
            delay(250)
            if (Mirror.session?.playbackState?.state in STARTED) return
        }
        val target = service(c)?.packageName ?: return
        val button = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(target)
        val receiver = c.packageManager.queryBroadcastReceivers(button, 0).firstOrNull()?.activityInfo ?: return
        button.component = ComponentName(receiver.packageName, receiver.name)
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            c.sendBroadcast(button.putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)))
        }
    }

    private fun row(id: String, title: CharSequence?, sub: CharSequence?, folder: Boolean, play: Boolean) = JSONObject()
        .put("id", id).put("t", title?.toString().orEmpty()).put("s", sub?.toString().orEmpty())
        .put("folder", folder).put("play", play)

    private fun error(what: String) = gzip(JSONObject().put("error", what))

    /** Messages are limited to 100 KB, so very long lists are cut. */
    internal fun pack(rows: List<JSONObject>): ByteArray {
        var n = rows.size
        while (true) {
            val out = gzip(JSONObject().put("items", JSONArray(rows.take(n))).put("cut", n < rows.size))
            if (out.size <= MAX_REPLY) return out
            n = n * 3 / 4
        }
    }

    private fun gzip(o: JSONObject): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(o.toString().toByteArray()) }
    }.toByteArray()
}
