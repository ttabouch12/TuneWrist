package io.github.ttabouch12.tunewrist

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.concurrent.TimeUnit

/** This app's own ADB key and connection. Its key is made on first use and stays in private storage. */
class Adb(c: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val cert: Certificate

    init {
        val keyFile = File(c.filesDir, "adb.key")
        val certFile = File(c.filesDir, "adb.crt")
        if (!keyFile.exists() || !certFile.exists()) {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            certFile.writeBytes(selfSigned(pair.public.encoded, pair.private))
            keyFile.writeBytes(pair.private.encoded)
        }
        key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
        cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certFile.readBytes()))
        api = Build.VERSION_CODES.R // the first version with pairing; watches run it too
        setTimeout(45, TimeUnit.SECONDS) // plain ADB waits for "Allow debugging?" on the watch
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = cert
    override fun getDeviceName() = "TuneWrist"

    fun shell(command: String): String = read("shell:$command")

    /** Installs an app from memory. Returns the package manager's answer. */
    fun install(apk: ByteArray, progress: (Int) -> Unit): String = read("exec:cmd package install -r -S ${apk.size}") { out ->
        val part = 32 * 1024
        for (from in apk.indices step part) {
            out(from, minOf(part, apk.size - from), apk)
            progress(((from + part).coerceAtMost(apk.size) * 100L / apk.size).toInt())
        }
    }

    private fun read(service: String, send: ((Int, Int, ByteArray) -> Unit) -> Unit = {}): String {
        // The library can miss the end of a command and then waits forever, so each command says when it is done.
        val stream = openStream("$service; echo $END")
        val answer = ByteArrayOutputStream()
        try {
            send { from, length, bytes -> stream.write(bytes, from, length) }
            val buffer = ByteArray(4096)
            while (!answer.toString().trimEnd().endsWith(END)) {
                val n = stream.read(buffer, 0, buffer.size)
                if (n < 0) break
                answer.write(buffer, 0, n)
            }
        } catch (e: IOException) {
            if (answer.size() == 0) throw e
        } finally {
            runCatching { stream.close() }
        }
        return answer.toString().trimEnd().removeSuffix(END).trim()
    }

    private companion object { const val END = "TuneWrist-end" }
}
/**
 * ADB ports announced on the Wi-Fi: [kind] is "pairing" or "connect".
 * [own] picks this phone's ports, otherwise only those of other devices.
 */
fun adbPorts(c: Context, kind: String, own: Boolean): Flow<List<InetSocketAddress>> = callbackFlow {
    val nsd = c.getSystemService(NsdManager::class.java)
    val found = LinkedHashMap<String, InetSocketAddress>()
    val waiting = ArrayDeque<NsdServiceInfo>()
    var busy = false

    // Older Android versions look up one service at a time.
    fun next() {
        if (busy) return
        val info = waiting.removeFirstOrNull() ?: return
        busy = true
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onServiceResolved(service: NsdServiceInfo) {
                launch {
                    busy = false
                    val host = address(service)
                    if (host != null && isOwn(host) == own) {
                        found[service.serviceName] = InetSocketAddress(host, service.port)
                        trySend(found.values.toList())
                    }
                    next()
                }
            }

            override fun onResolveFailed(service: NsdServiceInfo, code: Int) {
                launch {
                    delay(500)
                    busy = false
                    if (code == NsdManager.FAILURE_ALREADY_ACTIVE) waiting.add(info)
                    next()
                }
            }
        })
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) { launch { waiting.add(info); next() } }
        override fun onServiceLost(info: NsdServiceInfo) {
            launch { if (found.remove(info.serviceName) != null) trySend(found.values.toList()) }
        }
        override fun onStartDiscoveryFailed(type: String, code: Int) { close() }
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
    }
    trySend(emptyList())
    nsd.discoverServices("_adb-tls-$kind._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}

private fun address(info: NsdServiceInfo): InetAddress? {
    if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull { it is Inet4Address }?.let { return it }
    @Suppress("DEPRECATION")
    return info.host
}

private fun isOwn(host: InetAddress) = host.isLoopbackAddress || runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence().any { card -> card.inetAddresses.asSequence().any { it == host } }
}.getOrDefault(false)

/** The smallest X.509 certificate: ADB only reads the public key in it. */
private fun selfSigned(publicKey: ByteArray, key: PrivateKey): ByteArray {
    fun der(tag: Int, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { all, p -> all + p }
        val n = body.size
        val length = if (n < 128) byteArrayOf(n.toByte()) else BigInteger.valueOf(n.toLong()).toByteArray().dropWhile { it == 0.toByte() }
            .toByteArray().let { byteArrayOf((0x80 or it.size).toByte()) + it }
        return byteArrayOf(tag.toByte()) + length + body
    }
    fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    val sha256WithRsa = der(0x30, hex("06092A864886F70D01010B"), hex("0500"))
    val name = der(0x30, der(0x31, der(0x30, hex("0603550403"), der(0x0C, "TuneWrist".toByteArray()))))
    val valid = der(0x30, der(0x17, "200101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
    val content = der(
        0x30, der(0xA0, hex("020102")), hex("020101"), sha256WithRsa, name, valid, name, publicKey,
    )
    val signature = Signature.getInstance("SHA256withRSA").apply { initSign(key); update(content) }.sign()
    return der(0x30, content, sha256WithRsa, der(0x03, byteArrayOf(0), signature))
}
