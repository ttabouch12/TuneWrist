package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.google.android.gms.wearable.Wearable
import java.util.zip.GZIPInputStream

/** Runs what the watch would send: am broadcast -n .../.DebugReceiver --es do play|/list/queue --es arg x */
class DebugReceiver : BroadcastReceiver() {
    // Samsung hides logcat from adb, so write to Android/data/<id>/files/tw.txt
    private fun out(c: Context, s: String) = java.io.File(c.getExternalFilesDir(null), "tw.txt").appendText(s + "\n")

    override fun onReceive(context: Context, intent: Intent) {
        val what = intent.getStringExtra("do") ?: return
        val arg = intent.getStringExtra("arg").orEmpty()
        MainScope().launch {
            if (what == "dump") return@launch dump(context, arg)
            if (what.startsWith("/list")) {
                val bytes = Music.list(context.applicationContext, what, arg)
                out(context, "$what ${bytes.size}B " + String(GZIPInputStream(bytes.inputStream()).readBytes()).take(3000))
            } else if (what == "hello") {
                Music.open(context.applicationContext, "test")
            } else {
                Music.command(context.applicationContext, what, arg)
            }
            val s = Mirror.session
            out(context, "state=${s?.playbackState} shuffle=${s?.shuffleMode} repeat=${s?.repeatMode} extraBinder=${s?.isSessionReady}")
            out(context, "meta=${s?.metadata?.bundle?.keySet()?.joinToString { k -> k + "=" + s.metadata.bundle.get(k).toString().take(50) }}")
        }
    }

    /** Saves exactly what the watch would get, to replay it on a watch emulator. */
    private suspend fun dump(c: Context, folder: String) {
        val dir = c.getExternalFilesDir(null)!!
        val items = Wearable.getDataClient(c).dataItems.await()
        for (item in items) java.io.File(dir, item.uri.path!!.drop(1) + ".bin").writeBytes(item.data ?: byteArrayOf())
        items.release()
        java.io.File(dir, "list.bin").writeBytes(Music.list(c.applicationContext, "/list/browse", folder))
        java.io.File(dir, "top.bin").writeBytes(Music.list(c.applicationContext, "/list/browse", ""))
        out(c, "dumped")
    }
}
