package io.github.ttabouch12.tunewrist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/** A button YouTube Music offers for the current song. [icon] is a key for [Phone.icon]. */
data class Extra(val id: String, val name: String, val icon: Int)

data class Song(
    val active: Boolean = false,
    val playing: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val duration: Long = 0,
    val position: Long = 0,
    /** When [position] was true, on the elapsedRealtime clock. */
    val at: Long = 0,
    val volume: Int = 0,
    val volumeMax: Int = 15,
    val extras: List<Extra> = emptyList(),
    val cover: Bitmap? = null,
    val coverColour: Int = Look.colours[0].second,
) {
    val coverImage: ImageBitmap? by lazy { cover?.asImageBitmap() }

    fun positionNow(): Long {
        val p = if (playing) position + SystemClock.elapsedRealtime() - at else position
        return if (duration > 0) p.coerceIn(0, duration) else p.coerceAtLeast(0)
    }
}

data class Row(
    val id: String, val title: String, val subtitle: String,
    val folder: Boolean, val playable: Boolean, val current: Boolean,
)

/** [error] is null, "missing", "refused", "timeout" or "offline". */
data class Rows(val rows: List<Row> = emptyList(), val cut: Boolean = false, val error: String? = null)

/**
 * Everything the watch knows about the phone and everything it can ask.
 * What the phone sent last is kept in files, so the app, the tile and the watch face start with it at once.
 */
object Phone {
    val song = MutableStateFlow(Song())
    val offline = MutableStateFlow(false)
    /** The app itself is on screen (a tile on screen does not count). */
    val visible get() = "app" in viewers

    /** Who is on screen: "app", "tile". The phone sends live updates while there is anyone. */
    private val viewers = java.util.concurrent.CopyOnWriteArraySet<String>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val icons = ConcurrentHashMap<Int, ImageBitmap>()
    private val lists = ConcurrentHashMap<String, Rows>()
    private var node: String? = null
    private var restored = false
    private var newest = 0L

    fun icon(id: Int): ImageBitmap? = icons[id]

    // ---- what the phone sends

    @Synchronized
    fun restore(c: Context) {
        if (restored) return
        restored = true
        read(c, "art")?.let(::takeCover)
        read(c, "icons")?.let { takeIcons(DataMap.fromByteArray(it)) }
        read(c, "state")?.let { takeState(DataMap.fromByteArray(it), 0) }
    }

    /** A stored item: "state", "art" or "icons". Called on a background thread. */
    fun received(c: Context, name: String, map: DataMap, sent: Long) {
        restore(c)
        when (name) {
            "state" -> { takeState(map, sent); save(c, name, map.toByteArray()) }
            "icons" -> { takeIcons(map); save(c, name, map.toByteArray()) }
            "art" -> map.getByteArray("jpeg")?.let { takeCover(it); save(c, name, it) }
        }
    }

    private var onTileChange = {}

    private val live = MessageClient.OnMessageReceivedListener { event ->
        if (event.path == "/now") {
            node = event.sourceNodeId
            val before = song.value
            DataMap.fromByteArray(event.data).let { takeState(it, it.getLong("sent")) }
            val after = song.value
            if ("tile" in viewers && (before.title != after.title || before.playing != after.playing)) onTileChange()
        }
    }

    private fun takeState(m: DataMap, sent: Long) {
        if (sent < newest) return // a stored item that was overtaken by a live message
        newest = sent
        offline.value = false
        val title = m.getString("title", "")
        if (!m.getBoolean("playing") && jumping()) scope.launch {
            // Sent before the phone knew about the skip, unless nothing newer arrives.
            delay(JUMP_MS)
            if (newest == sent && !jumping()) song.update { it.copy(playing = false) }
        }
        val isLive = m.containsKey("pos")
        song.update { old ->
            val same = title == old.title
            old.copy(
                active = m.getBoolean("active"),
                playing = m.getBoolean("playing") || jumping(),
                title = title,
                artist = m.getString("artist", ""),
                duration = m.getLong("duration"),
                position = if (isLive) m.getLong("pos") else if (same) old.positionNow() else 0,
                at = SystemClock.elapsedRealtime(),
                volume = if (isLive && SystemClock.elapsedRealtime() - volumeTouched > 900) m.getInt("volume") else old.volume,
                volumeMax = if (isLive) m.getInt("volumeMax", 15).coerceAtLeast(1) else old.volumeMax,
                extras = m.getDataMapArrayList("actions").orEmpty().map {
                    Extra(it.getString("id", ""), it.getString("name", ""), it.getInt("icon"))
                },
            )
        }
    }

    private fun takeCover(jpeg: ByteArray) {
        val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return
        val colour = Look.colourOf(b)
        song.update { it.copy(cover = b, coverColour = colour) }
    }

    private fun takeIcons(m: DataMap) = m.keySet().forEach { key ->
        val png = m.getByteArray(key) ?: return@forEach
        BitmapFactory.decodeByteArray(png, 0, png.size)?.let { icons[key.toInt()] = it.asImageBitmap() }
    }

    // ---- what the watch asks

    /** [viewer] is on screen: ask for live updates. The app also warms up its lists. */
    @Synchronized
    fun open(c: Context, viewer: String = "app") {
        val app = c.applicationContext
        if (viewers.isEmpty()) Wearable.getMessageClient(app).addListener(live)
        viewers += viewer
        if (viewer == "tile") onTileChange = { TileService.getUpdater(app).requestUpdate(PlayerTile::class.java) }
        send(app, "hello")
        if (viewer != "app") return
        scope.launch {
            delay(1500)
            // Read the main folders ahead, so they are there when tapped.
            if (visible && age(app, "") > HOURS_6) browse(app, "").rows.filter { it.folder }.take(4).forEach {
                if (visible) browse(app, it.id)
            }
        }
    }

    /** Restores the link when Android stopped the app while [viewer] was still on screen. */
    fun keepOpen(c: Context, viewer: String) { if (viewer !in viewers) open(c, viewer) }

    @Synchronized
    fun close(c: Context, viewer: String = "app") {
        if (!viewers.remove(viewer) || viewers.isNotEmpty()) return
        Wearable.getMessageClient(c.applicationContext).removeListener(live)
        send(c, "bye")
    }

    /**
     * Names: play, pause, next, prev, seek (ms), action (Extra.id), item (Row.id), queue (Row.id), open, hello, bye.
     * The result shows at once; the phone's answer corrects it if needed.
     */
    fun send(c: Context, name: String, arg: String = ""): Job {
        when (name) {
            "play", "pause" -> {
                jumpedAt = -JUMP_MS
                song.update { it.copy(playing = name == "play", position = it.positionNow(), at = SystemClock.elapsedRealtime()) }
            }
            "next", "prev" -> {
                jumpedAt = SystemClock.elapsedRealtime()
                song.update { it.copy(playing = true, position = 0, at = jumpedAt) }
            }
            "seek" -> song.update { it.copy(position = arg.toLong(), at = SystemClock.elapsedRealtime()) }
        }
        val app = c.applicationContext
        return scope.launch { deliver(app, name, arg) }
    }

    /** Plays a list row and shows its title without waiting. */
    fun play(c: Context, command: String, row: Row) {
        jumpedAt = SystemClock.elapsedRealtime()
        song.update {
            it.copy(active = true, playing = true, title = row.title, artist = row.subtitle,
                position = 0, duration = 0, at = SystemClock.elapsedRealtime())
        }
        send(c, command, row.id)
    }

    /** Another song was asked for: until it starts, a "paused" from the phone is about the old one. */
    @Volatile private var jumpedAt = -JUMP_MS
    private fun jumping() = SystemClock.elapsedRealtime() - jumpedAt < JUMP_MS

    private var volumeTouched = 0L
    private var volumeJob: Job? = null

    /** Fast taps send only the latest level, one message at a time. */
    fun volume(c: Context, step: Int) {
        volumeTouched = SystemClock.elapsedRealtime()
        song.update { it.copy(volume = (it.volume + step).coerceIn(0, it.volumeMax)) }
        if (volumeJob?.isActive == true) return
        val app = c.applicationContext
        volumeJob = scope.launch {
            var sent = -1
            while (sent != song.value.volume) {
                sent = song.value.volume
                deliver(app, "volume", sent.toString())
            }
        }
    }

    private suspend fun deliver(c: Context, name: String, arg: String) {
        // Looking the phone up takes time, so the last known one is tried first.
        repeat(2) { attempt ->
            val to = node.takeIf { attempt == 0 } ?: find(c)
            if (to != null && runCatching {
                    Wearable.getMessageClient(c).sendMessage(to, "/cmd/$name", arg.toByteArray()).await()
                }.isSuccess
            ) {
                offline.value = false
                return
            }
        }
        offline.value = true
    }

    private suspend fun find(c: Context): String? =
        runCatching { Wearable.getNodeClient(c).connectedNodes.await() }.getOrNull()
            ?.let { nodes -> nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() }?.id.also { node = it }

    // ---- lists

    /** What [browse] returned last time, to show while the fresh list loads. */
    fun remembered(c: Context, folder: String): Rows? = lists[folder] ?: runCatching {
        parse(listFile(c, folder).readBytes()).also { lists[folder] = it }
    }.getOrNull()

    /** Children of a library folder; "" is the top level. Asks the phone only when the copy here is over 2 minutes old. */
    suspend fun browse(c: Context, folder: String, force: Boolean = false): Rows {
        if (!force && age(c, folder) < MINUTES_2) remembered(c, folder)?.let { return it }
        return list(c, "/list/browse", folder) { bytes, rows ->
            lists[folder] = rows
            listFile(c, folder).apply { parentFile!!.mkdirs() }.writeBytes(bytes)
        }
    }

    suspend fun queue(c: Context): Rows = list(c, "/list/queue", "") { _, _ -> }

    private suspend fun list(c: Context, path: String, arg: String, good: (ByteArray, Rows) -> Unit): Rows = try {
        val to = node ?: find(c)
        if (to == null) Rows(error = "offline") else withTimeout(20_000) {
            val bytes = Wearable.getMessageClient(c).sendRequest(to, path, arg.toByteArray()).await()
            parse(bytes).also { if (it.error == null) good(bytes, it) }
        }
    } catch (e: TimeoutCancellationException) {
        Rows(error = "timeout")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        node = null
        Rows(error = "offline")
    }

    private fun parse(zipped: ByteArray): Rows {
        val o = JSONObject(String(GZIPInputStream(zipped.inputStream()).readBytes()))
        if (o.has("error")) return Rows(error = o.getString("error"))
        val items = o.getJSONArray("items")
        return Rows(
            List(items.length()) { i ->
                items.getJSONObject(i).run {
                    Row(getString("id"), getString("t"), getString("s"), getBoolean("folder"), getBoolean("play"), optBoolean("on"))
                }
            },
            o.getBoolean("cut"),
        )
    }

    // ---- files

    private const val JUMP_MS = 3000L
    private const val MINUTES_2 = 120_000L
    private const val HOURS_6 = 21_600_000L

    private fun listFile(c: Context, folder: String) =
        File(c.filesDir, "lists/" + java.util.UUID.nameUUIDFromBytes(folder.toByteArray()))
    private fun age(c: Context, folder: String) = System.currentTimeMillis() - listFile(c, folder).lastModified()
    private fun read(c: Context, name: String) = runCatching { File(c.filesDir, "$name.bin").readBytes() }.getOrNull()
    private fun save(c: Context, name: String, bytes: ByteArray) {
        val part = File(c.filesDir, "$name.part")
        part.writeBytes(bytes)
        part.renameTo(File(c.filesDir, "$name.bin"))
    }
}
