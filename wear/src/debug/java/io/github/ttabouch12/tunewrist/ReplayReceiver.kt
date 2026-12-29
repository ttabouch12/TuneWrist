package io.github.ttabouch12.tunewrist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.io.File

/** Replays what the phone's DebugReceiver dumped, for emulators without a paired phone. */
class ReplayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val dir = context.filesDir
        Phone.replay("", File(dir, "top.bin").readBytes())
        Phone.replay(intent.getStringExtra("folder").orEmpty(), File(dir, "list.bin").readBytes())
        val request = PutDataMapRequest.create("/state").setUrgent()
        request.dataMap.putAll(DataMap.fromByteArray(File(dir, "state.bin").readBytes()))
        request.dataMap.putAsset("art", Asset.createFromBytes(File(dir, "art.jpg").readBytes()))
        request.dataMap.putBoolean("playing", intent.getBooleanExtra("playing", true))
        request.dataMap.putLong("at", System.currentTimeMillis())
        Wearable.getDataClient(context).putDataItem(request.asPutDataRequest())
    }
}
