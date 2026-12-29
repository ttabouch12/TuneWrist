package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.GZIPOutputStream

/**
 * Sends a state through this watch's own data layer, for emulators without a phone:
 * what the phone's DebugReceiver dumped, or with "--ez demo true" invented songs for screenshots.
 */
class ReplayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val demo = intent.getBooleanExtra("demo", false)
        if (demo) lists(context)
        for (name in if (demo) listOf("art", "state") else listOf("icons", "art", "state")) {
            val request = PutDataMapRequest.create("/$name").setUrgent()
            request.dataMap.putAll(
                if (!demo) DataMap.fromByteArray(File(context.filesDir, "replay/$name.bin").readBytes())
                else if (name == "art") DataMap().apply { putByteArray("jpeg", cover(context)) }
                else DataMap().apply {
                    putBoolean("active", true)
                    putString("title", "Rainy Day Hop")
                    putString("artist", "The Lily Pads")
                    putLong("duration", 214_000)
                },
            )
            if (name == "state") {
                request.dataMap.putBoolean("playing", intent.getBooleanExtra("playing", true))
                intent.getStringExtra("title")?.let { request.dataMap.putString("title", it) }
                request.dataMap.putLong("sent", System.currentTimeMillis())
            }
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest())
        }
    }

    private fun cover(c: Context): ByteArray {
        val b = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val sky = Paint().apply { shader = LinearGradient(0f, 0f, 240f, 240f, 0xFF4B2A86.toInt(), 0xFF1597A5.toInt(), Shader.TileMode.CLAMP) }
        Canvas(b).apply {
            drawPaint(sky)
            drawBitmap(BitmapFactory.decodeResource(c.resources, R.drawable.frog), null, Rect(20, 20, 220, 220), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    private fun lists(c: Context) {
        fun save(folder: String, isFolder: Boolean, rows: List<Pair<String, String>>) {
            val items = JSONArray(rows.map { (title, sub) ->
                JSONObject().put("id", "demo:$title").put("t", title).put("s", sub).put("folder", isFolder).put("play", !isFolder)
            })
            val file = File(c.filesDir, "lists/" + UUID.nameUUIDFromBytes(folder.toByteArray()))
            file.parentFile!!.mkdirs()
            GZIPOutputStream(file.outputStream()).use { it.write(JSONObject().put("items", items).put("cut", false).toString().toByteArray()) }
        }
        save("", true, listOf("Last played", "Playlists", "Albums", "Songs", "Artists", "Podcasts", "Home").map { it to "" })
        save("demo:Playlists", false, listOf(
            "Liked Music" to "Auto playlist", "Pond Party" to "Playlist, 42 songs", "Morning Croak" to "Playlist, 18 songs",
            "Focus Swamp" to "Playlist, 60 songs", "Rain Sounds" to "Playlist, 12 songs",
        ))
    }
}
