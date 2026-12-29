package io.github.ttabouch12.tunewrist

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import kotlin.coroutines.resume

/** Installs the watch app that is packed inside this app, over the watch's Wireless debugging. */
class WatchInstallActivity : Activity() {
    private class Problem(message: String) : Exception(message)

    private val scope = MainScope()
    private var search: Job? = null
    private val pairingPorts = MutableStateFlow(emptyList<InetSocketAddress>())
    private val mainPorts = MutableStateFlow(emptyList<InetSocketAddress>())
    private lateinit var found: TextView
    private lateinit var code: EditText
    private lateinit var manual: LinearLayout
    private lateinit var pairAt: EditText
    private lateinit var connectAt: EditText
    private lateinit var go: Button
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pad = (20 * resources.displayMetrics.density).toInt()
        found = text("")
        code = field("6-digit code (empty if paired before)", InputType.TYPE_CLASS_NUMBER)
        pairAt = field("Pairing address, like 192.168.1.20:37215", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        connectAt = field("Main address, like 192.168.1.20:41234", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        manual = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(text("The pairing address is on the page with the code. The main address is on the Wireless debugging page; its number after the colon is different.\n\nOlder \"Debug over Wi-Fi\": leave the code and the pairing address empty."))
            addView(pairAt)
            addView(connectAt)
        }
        go = button("Install on the watch") { start() }
        status = text("").apply { setTextIsSelectable(true) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(text("On the watch, on the same Wi-Fi as this phone:\n\n" +
                "1.  Settings > System > About: tap \"Build number\" 7 times.\n\n" +
                "2.  Settings > Developer options: turn on ADB debugging and Wireless debugging.\n\n" +
                "3.  Wireless debugging > Pair new device. Keep the code on the screen and type it here."))
            addView(found)
            addView(code)
            addView(go)
            addView(status)
            addView(button("Watch not found? Type its address") {
                manual.visibility = if (manual.visibility == View.GONE) View.VISIBLE else View.GONE
            })
            addView(manual)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }

    override fun onStart() {
        super.onStart()
        if (search?.isActive == true) return
        search = scope.launch {
            launch { adbPorts(this@WatchInstallActivity, "pairing", own = false).collect { pairingPorts.value = it } }
            launch { adbPorts(this@WatchInstallActivity, "connect", own = false).collect { mainPorts.value = it } }
            pairingPorts.collect { list ->
                found.text = list.lastOrNull()?.let { "\u2713  Found: ${it.address.hostAddress}. Type its code." }
                    ?: "Looking for the watch\u2026"
            }
        }
    }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun start() {
        go.isEnabled = false
        val digits = code.text.filter(Char::isDigit).toString()
        val typedPairing = pairAt.text.toString()
        val typedMain = connectAt.text.toString()
        scope.launch {
            status.text = try {
                install(digits, typedPairing, typedMain)
                code.text.clear()
                "\u2713  Done. Open TuneWrist on the watch. You can turn Wireless debugging off there now."
            } catch (e: Problem) {
                "\u2717  ${e.message}"
            } catch (e: Exception) {
                "\u2717  Lost the watch: ${e.message ?: e.javaClass.simpleName}. Check that both are on the same Wi-Fi and try again."
            }
            go.isEnabled = true
        }
    }

    private suspend fun install(digits: String, typedPairing: String, typedMain: String) = withContext(Dispatchers.IO) {
        val adb = Adb(this@WatchInstallActivity)
        try {
            val main = if (typedMain.isBlank()) null else address(typedMain, 5555)
            var host: String? = null
            if (digits.isNotEmpty()) {
                if (digits.length != 6) throw Problem("The code has 6 digits.")
                val at = if (typedPairing.isBlank()) pairingPorts.value.lastOrNull() else address(typedPairing, null)
                if (at == null) throw Problem("The watch was not found. Keep its pairing page open, or type its address below.")
                say("Pairing\u2026")
                runCatching { adb.pair(at.hostString, at.port, digits) }
                    .onFailure { throw Problem("Pairing failed. The watch shows a new code each time: go back there, open it again and type the new one.") }
                host = at.hostString
            }
            say(if (main != null && digits.isEmpty()) "Connecting\u2026 If the watch asks \"Allow debugging?\", accept." else "Connecting\u2026")
            connect(adb, main, host)
            if ("watch" !in adb.shell("getprop ro.build.characteristics")) {
                throw Problem("That device is not a watch. Nothing was changed on it.")
            }

            val apk = assets.open("watch.apk").use { it.readBytes() }
            var answer = send(adb, apk)
            if ("INSTALL_FAILED_UPDATE_INCOMPATIBLE" in answer) {
                if (!mayRemoveOld()) throw Problem("Stopped. The old TuneWrist is still on the watch.")
                adb.shell("cmd package uninstall $packageName")
                answer = send(adb, apk)
            }
            if ("Success" !in answer) throw Problem("The watch refused the app: ${answer.lines().last().take(200)}")
            say("Installed. Making it fast, this can take a minute\u2026")
            adb.shell("cmd package compile -m speed -f $packageName") // only speed: the app also works without it
        } finally {
            runCatching { adb.close() }
        }
    }

    private suspend fun connect(adb: Adb, typed: InetSocketAddress?, host: String?) {
        fun tryAll(list: List<InetSocketAddress>) = list.any {
            try {
                adb.connect(it.hostString, it.port)
            } catch (e: AdbPairingRequiredException) {
                if (typed != null) throw Problem("The watch wants to be paired first. Open its pairing page and type the code.")
                false
            } catch (e: Exception) {
                runCatching { adb.disconnect() }
                false
            }
        }
        if (typed != null) {
            if (!tryAll(listOf(typed))) throw Problem("No answer at ${typed.hostString}:${typed.port}. Check the address on the watch.")
            return
        }
        // Right after pairing the watch may need a moment to announce its main port.
        withTimeoutOrNull(20_000) {
            mainPorts.first { list ->
                withContext(Dispatchers.IO) { tryAll(list.filter { host == null || it.address.hostAddress == host }) }
            }
        } ?: throw Problem(
            if (host == null) "No paired watch found. Open the watch's pairing page and type its code."
            else "Paired, but the watch's main port was not found. Type the main address below, leave the code empty, and try again.",
        )
    }

    private suspend fun send(adb: Adb, apk: ByteArray): String = adb.install(apk) { percent ->
        runOnUiThread { status.text = if (percent < 100) "Copying to the watch\u2026 $percent%" else "Installing\u2026" }
    }

    private suspend fun mayRemoveOld(): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { answer ->
            AlertDialog.Builder(this@WatchInstallActivity)
                .setTitle("Replace the old version?")
                .setMessage("The TuneWrist on the watch has a different signature. It must be removed first. Its settings are lost.")
                .setPositiveButton("Remove and install") { _, _ -> answer.resume(true) }
                .setNegativeButton("Cancel") { _, _ -> answer.resume(false) }
                .setCancelable(false)
                .show()
        }
    }

    private suspend fun say(s: String) = withContext(Dispatchers.Main) { status.text = s }

    private fun address(typed: String, defaultPort: Int?): InetSocketAddress {
        val parts = typed.trim().split(":")
        val port = if (parts.size == 1) defaultPort else parts[1].toIntOrNull()
        val ok = port != null && parts.size <= 2 && parts[0].matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) && port in 1..65535
        if (!ok) throw Problem("\"$typed\" is not an address like 192.168.1.20:41234.")
        return InetSocketAddress(parts[0], port)
    }

    private fun text(s: String) = TextView(this).apply {
        text = s
        textSize = 16f
        setPadding(0, 0, 0, (14 * resources.displayMetrics.density).toInt())
    }

    private fun field(label: String, type: Int) = EditText(this).apply { hint = label; inputType = type; setSingleLine() }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}
