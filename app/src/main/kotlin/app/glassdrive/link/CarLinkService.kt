package app.glassdrive.link

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.IBinder
import android.util.Log
import app.glassdrive.protocol.AapSession
import app.glassdrive.protocol.WirelessBootstrap
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * M0: waits for the head unit (Carlinkit dongle) on the wireless Android Auto RFCOMM service,
 * joins its Wi-Fi, opens the TCP connection and runs the AAP handshake as far as it goes.
 * Google's Android Auto must be disabled, otherwise it owns the RFCOMM service.
 */
class CarLinkService : Service() {

    private var serverSocket: BluetoothServerSocket? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (!running) {
            running = true
            thread(name = "car-link") { listenLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { serverSocket?.close() }
        releaseWifi()
        log("service stopped")
        super.onDestroy()
    }

    /**
     * The head unit offers the AA RFCOMM service; the phone connects to it once Bluetooth
     * (HFP) is up. Tries every bonded device that looks like a head unit, every few seconds.
     */
    @SuppressLint("MissingPermission")
    private fun listenLoop() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val uuid = UUID.fromString(WirelessBootstrap.SERVICE_UUID)
        log("looking for a head unit offering ${WirelessBootstrap.SERVICE_UUID}")
        while (running) {
            val candidates = adapter.bondedDevices.filter { d ->
                d.uuids?.any { it.uuid == uuid } == true || d.name?.contains("auto", ignoreCase = true) == true
            }
            for (device in candidates) {
                if (!running) break
                try {
                    val bt = device.createRfcommSocketToServiceRecord(uuid)
                    adapter.cancelDiscovery()
                    bt.connect()
                    log("RFCOMM connected: ${device.name} ${device.address}")
                    bt.use { bootstrap(WirelessBootstrap.Channel(it.inputStream, it.outputStream), it.inputStream, device.name ?: "") }
                } catch (e: Exception) {
                    if (running) log("${device.name}: ${e.message ?: e}")
                } finally {
                    releaseWifi()
                }
            }
            Thread.sleep(5000)
        }
    }

    private fun bootstrap(ch: WirelessBootstrap.Channel, input: java.io.InputStream, hu: String) {
        var target: WirelessBootstrap.Target? = null
        var versionDone = false
        var infoRequested = false
        while (true) {
            if (versionDone && !infoRequested && !waitFor(input, 5000)) {
                log("HU silent, asking for Wi-Fi info")
                ch.write(WirelessBootstrap.INFO_REQUEST); infoRequested = true
                continue
            }
            val m = ch.read()
            when (m.id) {
                WirelessBootstrap.START_REQUEST -> {
                    target = WirelessBootstrap.parseStart(m.payload)
                    log("HU start request: $target")
                    // Google's order: answer the start request at once, then ask for Wi-Fi info
                    ch.write(WirelessBootstrap.START_RESPONSE, WirelessBootstrap.startResponse(target))
                    if (!infoRequested) { ch.write(WirelessBootstrap.INFO_REQUEST); infoRequested = true }
                }
                WirelessBootstrap.INFO_RESPONSE -> {
                    val info = WirelessBootstrap.parseInfo(m.payload)
                    log("HU Wi-Fi: ssid=${info.ssid} key=${info.key.length} chars bssid=${info.bssid} security=${info.securityMode} ap=${info.apType}")
                    val network = joinWifi(info)
                    val t = target ?: WirelessBootstrap.Target(gateway(network), 54321)
                    log("Wi-Fi joined, connecting TCP ${t.ip}:${t.port}")
                    val sock = network.socketFactory.createSocket()
                    sock.connect(InetSocketAddress(t.ip, t.port), 5000)
                    sock.soTimeout = 3000
                    if (target == null) ch.write(WirelessBootstrap.START_RESPONSE, WirelessBootstrap.startResponse(t))
                    ch.write(WirelessBootstrap.CONNECT_STATUS, WirelessBootstrap.connectStatus())
                    log("TCP connected, starting AAP")
                    sock.use {
                        lateinit var session: AapSession
                        session = AapSession(it.getInputStream(), it.getOutputStream(), ::log,
                            onIdle = { session.sendVersionRequest() })
                        try {
                            session.run()
                        } finally {
                            log("AAP ended at stage ${session.stage}")
                        }
                    }
                    return
                }
                WirelessBootstrap.VERSION_REQUEST -> {
                    log("HU bootstrap version request: ${m.payload.toHex()}")
                    ch.write(WirelessBootstrap.VERSION_RESPONSE, WirelessBootstrap.versionResponse())
                    versionDone = true
                }
                WirelessBootstrap.PING_REQUEST -> ch.write(WirelessBootstrap.PING_RESPONSE, m.payload)
                else -> log("RFCOMM message ${m.id}: ${m.payload.toHex()}")
            }
        }
    }

    private fun joinWifi(info: WirelessBootstrap.WifiInfo): Network {
        val spec = WifiNetworkSpecifier.Builder().setSsid(info.ssid).setWpa2Passphrase(info.key).apply {
            info.bssid?.let { b -> runCatching { setBssid(MacAddress.fromString(b)) } }
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val result = CompletableFuture<Network>()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { result.complete(network) }
            override fun onUnavailable() { result.completeExceptionally(IllegalStateException("Wi-Fi unavailable")) }
        }
        wifiCallback = cb
        getSystemService(ConnectivityManager::class.java).requestNetwork(request, cb)
        return result.get(180, TimeUnit.SECONDS)
    }

    /** Head unit address when it did not send a start request: the Wi-Fi's default gateway. */
    private fun gateway(network: Network): String {
        val lp = getSystemService(ConnectivityManager::class.java).getLinkProperties(network)
        return lp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway != null }?.gateway?.hostAddress
            ?: lp?.dhcpServerAddress?.hostAddress ?: error("no gateway on head unit Wi-Fi")
    }

    private fun releaseWifi() {
        wifiCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        wifiCallback = null
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("link", "Car link", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "link")
            .setContentTitle("GlassDrive")
            .setContentText("Waiting for the car")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .build()
    }

    private fun waitFor(input: java.io.InputStream, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (input.available() > 0) return true
            Thread.sleep(100)
        }
        return false
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        const val ACTION_STOP = "app.glassdrive.STOP"
        private const val TAG = "GlassDrive"
        val history = ArrayList<String>()
        var listener: ((String) -> Unit)? = null

        fun log(msg: String) {
            Log.i(TAG, msg)
            synchronized(history) { history += msg; if (history.size > 500) history.removeAt(0) }
            listener?.invoke(msg)
        }
    }
}
