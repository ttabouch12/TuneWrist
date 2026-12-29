package io.github.ttabouch12.tunewrist

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Two permissions and a self-test. Everything else happens on the watch. */
class SetupActivity : Activity() {
    private val scope = MainScope()
    private var check: Job? = null
    private lateinit var status: TextView
    private lateinit var access: Button
    private lateinit var battery: Button

    @SuppressLint("BatteryLife") // Without it Android blocks starting music while the phone is locked.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 16f; setPadding(0, 0, 0, pad) }
        access = button("Allow access to the music player") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        battery = button("Allow it to run in the background") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status)
            addView(access)
            addView(battery)
            addView(button("Check again") { refresh() })
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun refresh() {
        val hasAccess = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, PlaybackWatcher::class.java))
        val unrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        access.visibility = if (hasAccess) View.GONE else View.VISIBLE
        battery.visibility = if (unrestricted) View.GONE else View.VISIBLE
        val lines = mutableListOf(
            mark(hasAccess, "Music player access (optional: watch face, tile and auto-open while the watch app is closed)"),
            mark(unrestricted, "Background use"),
        )
        status.text = (lines + "Checking\u2026").joinToString("\n\n")
        check?.cancel()
        check = scope.launch {
            val watch = runCatching { Wearable.getNodeClient(this@SetupActivity).connectedNodes.await() }.getOrNull().orEmpty()
            lines += mark(watch.isNotEmpty(), "Watch: " + (watch.joinToString { it.displayName }.ifEmpty { "not connected" }))
            lines += library()
            status.text = lines.joinToString("\n\n")
        }
    }

    private suspend fun library(): String {
        val app = Music.service(this) ?: return mark(false, "YouTube Music is not installed")
        if (Music.browser(this) == null) {
            return mark(false, "${app.packageName} refused the connection. Update Morphe's patches, then patch it again with \"Android Auto third-party apps\" on.")
        }
        val top = Music.children(this, "") ?: return mark(false, "YouTube Music did not send its library. Open it once, then check again.")
        return mark(top.isNotEmpty(), "Library: " + top.joinToString { it.description.title ?: "?" }.ifEmpty { "empty" })
    }

    private fun mark(ok: Boolean, text: String) = (if (ok) "\u2713  " else "\u2717  ") + text
}
