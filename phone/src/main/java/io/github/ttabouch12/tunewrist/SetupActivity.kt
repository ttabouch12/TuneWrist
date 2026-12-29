package io.github.ttabouch12.tunewrist

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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

/** Sets up this phone and the watch, and tests both. Everything else happens on the watch. */
class SetupActivity : Activity() {
    private val scope = MainScope()
    private var check: Job? = null
    private lateinit var status: TextView
    private lateinit var automatic: Button
    private lateinit var access: Button
    private lateinit var battery: Button

    @SuppressLint("BatteryLife") // Without it Android blocks starting music while the phone is locked.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 16f; setPadding(0, 0, 0, pad) }
        automatic = button("Set up this phone") { explain() }
        access = button("By hand: access to the music player") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        battery = button("By hand: run in the background") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status)
            addView(automatic)
            addView(button("Install on the watch") { startActivity(Intent(this@SetupActivity, WatchInstallActivity::class.java)) })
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

    /** Needs notifications: the pairing code is typed into one. */
    private fun explain() {
        if (Build.VERSION.SDK_INT < 30) return tell("Android 11 or newer is needed for this. Use the \"By hand\" buttons.")
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return requestPermissions(arrayOf(POST_NOTIFICATIONS), 1)
        }
        if (Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 0) {
            return tell("Developer options are off.\n\nOpen \"About phone\", tap \"Build number\" 7 times, then come back here.", "About phone") {
                startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            }
        }
        tell(
            "Connect to Wi-Fi first.\n\n" +
                "1.  Turn on \"Wireless debugging\" and open it.\n\n" +
                "2.  Tap \"Pair device with pairing code\".\n\n" +
                "3.  Pull down the notification from this app, tap \"Enter code\" and type the 6 digits.\n\n" +
                "The app then gives itself the two permissions on this page, and turns Wireless debugging off.",
            "Open settings",
        ) {
            PhoneSetupService.start(this)
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    .putExtra(":settings:fragment_args_key", "toggle_adb_wireless") // scrolls to the row, where supported
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) explain()
        else tell("Notifications are needed to type the pairing code. Allow them in this app's settings, or use the \"By hand\" buttons.")
    }

    private fun tell(text: String, action: String = "OK", onAction: () -> Unit = {}) {
        AlertDialog.Builder(this).setMessage(text).setPositiveButton(action) { _, _ -> onAction() }
            .apply { if (action != "OK") setNegativeButton("Cancel", null) }.show()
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
        automatic.visibility = if (hasAccess && unrestricted) View.GONE else View.VISIBLE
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
