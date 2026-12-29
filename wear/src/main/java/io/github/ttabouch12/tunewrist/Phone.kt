package io.github.ttabouch12.tunewrist

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.zip.GZIPInputStream

/** A button YouTube Music offers for the current song: like, dislike, shuffle, repeat... */
class Extra(val id: String, val name: String, val icon: ImageBitmap?)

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
    val art: ImageBitmap? = null,
) {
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

/** Everything the watch knows about the phone and everything it can ask. */
object Phone {
    val song = MutableStateFlow(Song())
    val offline = MutableStateFlow(false)
    var visible = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val folders = HashMap<String, Rows>()
    private var artAsset: Asset? = null

    /** Reads the last state the phone sent; it is stored on the watch, so this is instant. */
    suspend fun load(c: Context) {
        val items = Wearable.getDataClient(c).dataItems.await()
        val map = items.firstOrNull { it.uri.path == "/state" }?.let { DataMapItem.fromDataItem(it.freeze()).dataMap }
        items.release()
        if (map != null) show(c, map)
        offline.value = node(c) == null
    }

    suspend fun show(c: Context, m: DataMap) {
        val asset = m.getAsset("art")
        val sameArt = asset == artAsset
        val new = Song(
            active = m.getBoolean("active"),
            playing = m.getBoolean("playing"),
            title = m.getString("title", ""),
            artist = m.getString("artist", ""),
            duration = m.getLong("duration"),
            position = m.getLong("pos"),
            at = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - m.getLong("at")).coerceAtLeast(0),
            volume = m.getInt("volume"),
            volumeMax = m.getInt("volumeMax", 15).coerceAtLeast(1),
            extras = m.getDataMapArrayList("actions").orEmpty().map { a ->
                val png = a.getByteArray("icon")
                Extra(
                    a.getString("id", ""), a.getString("name", ""),
                    png?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() },
                )
            },
            art = if (sameArt) song.value.art else null,
        )
        offline.value = false
        song.value = new
        if (sameArt) return
        artAsset = asset
        val art = asset?.let {
            withContext(Dispatchers.IO) {
                runCatching {
                    Wearable.getDataClient(c).getFdForAsset(it).await().inputStream.use(BitmapFactory::decodeStream)
                }.getOrNull()
            }
        }
        // A newer song may have arrived while this picture was loading.
        if (artAsset == asset) song.update { it.copy(art = art?.asImageBitmap()) }
    }

    /** Names: play, pause, next, prev, seek (ms), volume (level), action (Extra.id), item (Row.id), queue (Row.id), open. */
    fun send(c: Context, name: String, arg: String = "") {
        // Show the result now; the phone's answer corrects it if needed.
        when (name) {
            "play", "pause" -> song.update {
                it.copy(playing = name == "play", position = it.positionNow(), at = SystemClock.elapsedRealtime())
            }
            "seek" -> song.update { it.copy(position = arg.toLong(), at = SystemClock.elapsedRealtime()) }
            "volume" -> song.update { it.copy(volume = arg.toInt()) }
        }
        val app = c.applicationContext
        scope.launch {
            val node = node(app)
            offline.value = node == null || runCatching {
                Wearable.getMessageClient(app).sendMessage(node, "/cmd/$name", arg.toByteArray()).await()
            }.isFailure
        }
    }

    /** What [browse] returned last time, to show while the fresh list loads. */
    fun remembered(folder: String): Rows? = folders[folder]

    /** Children of a library folder; "" is the top level. */
    suspend fun browse(c: Context, folder: String): Rows =
        list(c, "/list/browse", folder).also { if (it.error == null) folders[folder] = it }

    /** For tests: remembers a raw phone answer. */
    internal fun replay(folder: String, zipped: ByteArray) { folders[folder] = parse(zipped) }

    suspend fun queue(c: Context): Rows = list(c, "/list/queue", "")

    private suspend fun list(c: Context, path: String, arg: String): Rows = try {
        val node = node(c)
        if (node == null) Rows(error = "offline") else withTimeout(20_000) {
            parse(Wearable.getMessageClient(c).sendRequest(node, path, arg.toByteArray()).await())
        }
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        Rows(error = "timeout")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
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

    private suspend fun node(c: Context): String? =
        runCatching { Wearable.getNodeClient(c).connectedNodes.await() }.getOrNull()
            ?.let { nodes -> nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() }?.id
}
