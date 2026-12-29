package io.github.ttabouch12.tunewrist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gives this app its two permissions through the phone's own Wireless debugging.
 * The pairing code disappears when the user leaves that settings page, so it is typed into a notification.
 */
class PhoneSetupService : Service() {
    private val scope = MainScope()
    private var search: Job? = null
    private var port: Int? = null
    private var working = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(NotificationChannel(CHANNEL, "Setup", NotificationManager.IMPORTANCE_HIGH))
        n.cancel(RESULT)
        val first = note("Waiting for the pairing code", "Turn on Wireless debugging, then tap \"Pair device with pairing code\".")
        if (Build.VERSION.SDK_INT >= 34) startForeground(RUNNING, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        else startForeground(RUNNING, first)

        val code = intent?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(CODE)?.filter(Char::isDigit)?.toString()
        if (code != null) work(code) else if (search == null) search = scope.launch {
            adbPorts(this@PhoneSetupService, "pairing", own = true).collect { found ->
                port = found.lastOrNull()?.port
                if (!working) ask()
            }
        } else ask()
        return START_NOT_STICKY
    }

    /** Android ends a short service after 3 minutes. */
    override fun onTimeout(startId: Int) = finish("Setup stopped", "It took too long. Start it again in the app.")

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ask(problem: String? = null) {
        val shown = if (port == null) {
            note("Waiting for the pairing code", problem ?: "Turn on Wireless debugging, then tap \"Pair device with pairing code\".")
        } else {
            note(problem ?: "Pairing page found", "Tap \"Enter code\" and type the 6 digits you see.", reply = true)
        }
        getSystemService(NotificationManager::class.java).notify(RUNNING, shown)
    }

    private fun work(code: String) {
        val at = port
        if (working) return
        if (code.length != 6) return ask("The code has 6 digits")
        if (at == null) return ask("The pairing page was closed. Open it again for a new code.")
        working = true
        getSystemService(NotificationManager::class.java).notify(RUNNING, note("Setting up\u2026", "This takes a few seconds."))
        scope.launch {
            val problem = withContext(Dispatchers.IO) { setUp(at, code) }
            working = false
            if (problem == null) finish("Phone is ready", "All permissions are set. Wireless debugging is off again.") else ask(problem)
        }
    }

    /** Null when all went well. */
    private suspend fun setUp(pairingPort: Int, code: String): String? {
        val adb = Adb(this)
        try {
            runCatching { adb.pair(HOST, pairingPort, code) }.onFailure { return "Wrong or old code. Open the pairing page again." }
            // The list can still hold ports from an earlier session, so try each one.
            val connected = withTimeoutOrNull(20_000) {
                adbPorts(this@PhoneSetupService, "connect", own = true).first { found ->
                    found.any { withContext(Dispatchers.IO) { runCatching { adb.connect(HOST, it.port) }.getOrDefault(false) } }
                }
            }
            if (connected == null) return "Paired, but could not connect. Turn Wireless debugging off and on, then try again."
            adb.shell("appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
            adb.shell("cmd notification allow_listener $packageName/${PlaybackWatcher::class.java.name}")
            adb.shell("dumpsys deviceidle whitelist +$packageName")
            runCatching { adb.shell("settings put global adb_wifi_enabled 0") } // ends this connection too
            return null
        } catch (e: Exception) {
            return "Setup failed: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            runCatching { adb.close() }
        }
    }

    private fun finish(title: String, text: String) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).notify(RESULT, note(title, text, ongoing = false))
        stopSelf()
    }

    private fun note(title: String, text: String, reply: Boolean = false, ongoing: Boolean = true): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(ongoing).setAutoCancel(!ongoing)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                if (reply) {
                    // Must be mutable: Android adds the typed text to it.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    val send = PendingIntent.getService(this@PhoneSetupService, 1, Intent(this@PhoneSetupService, PhoneSetupService::class.java), flags)
                    addAction(
                        Notification.Action.Builder(null as Icon?, "Enter code", send)
                            .addRemoteInput(RemoteInput.Builder(CODE).setLabel("6-digit code").build()).build(),
                    )
                }
            }.build()
    }

    companion object {
        private const val CHANNEL = "setup"
        private const val CODE = "code"
        private const val HOST = "127.0.0.1"
        private const val RUNNING = 1
        private const val RESULT = 2

        fun start(c: Context) { c.startForegroundService(Intent(c, PhoneSetupService::class.java)) }
    }
}
