package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.io.File

/** Sends what the phone's DebugReceiver dumped through this watch's own data layer, for emulators without a phone. */
class ReplayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        for (name in listOf("icons", "art", "state")) {
            val request = PutDataMapRequest.create("/$name").setUrgent()
            request.dataMap.putAll(DataMap.fromByteArray(File(context.filesDir, "replay/$name.bin").readBytes()))
            if (name == "state") {
                request.dataMap.putBoolean("playing", intent.getBooleanExtra("playing", true))
                intent.getStringExtra("title")?.let { request.dataMap.putString("title", it) }
                request.dataMap.putLong("sent", System.currentTimeMillis())
            }
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest())
        }
    }
}
