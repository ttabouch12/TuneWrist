package io.github.ttabouch12.tunewrist

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.asTask

/** Receives what the watch asks for. */
class WatchService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val name = event.path.removePrefix("/cmd/")
        val arg = String(event.data)
        when (name) {
            "volume" -> arg.toIntOrNull()?.let {
                getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, it, 0)
            }
            "hello" -> scope.launch { Music.open(applicationContext, event.sourceNodeId) }
            "bye" -> scope.launch { Music.close(applicationContext) }
            // Only the phone may open an app on the watch from the background.
            "open" -> RemoteActivityHelper(applicationContext).startRemoteActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("tunewrist://player")).addCategory(Intent.CATEGORY_BROWSABLE),
                event.sourceNodeId,
            )
            else -> scope.launch { Music.command(applicationContext, name, arg) }
        }
    }

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? =
        scope.async { Music.list(applicationContext, path, String(request)) }.asTask()

    private companion object {
        // Outlives the service, which Android stops as soon as onMessageReceived returns.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
