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
import android.os.PowerManager
import android.util.Log
import app.glassdrive.car.CarDisplay
import app.glassdrive.car.CarShell
import app.glassdrive.notify.MediaHub
import app.glassdrive.protocol.AapServices
import app.glassdrive.protocol.AapSession
import app.glassdrive.protocol.HeadUnit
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
@Suppress("DEPRECATION")
class CarLinkService : Service() {

    private var serverSocket: BluetoothServerSocket? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (!running) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "GlassDrive:car-link",
            ).apply { acquire() }

            running = true
            logFile = java.io.File(filesDir, "glassdrive.log").also { if (it.length() > 2_000_000) it.delete() }
            app.glassdrive.audio.CarAudio.restorePhone(this) // after a crash mid-drive
            app.glassdrive.maps.MapsHost.restorePowerOnStart(::log) // re-enable screensaver if a crash left it off
            thread(name = "car-link") { listenLoop() }
            thread(name = "dhu-link") { dhuLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { serverSocket?.close() }
        releaseWifi()
        wakeLock?.let { runCatching { if (it.isHeld) it.release() } }
        wakeLock = null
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
        var delay = 2500L
        while (running) {
            val bonded = try { adapter.bondedDevices } catch (e: SecurityException) {
                log("no BLUETOOTH_CONNECT permission, retrying"); Thread.sleep(5000); continue
            }
            val candidates = bonded.filter { d ->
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
                    delay = 2500L
                } catch (e: Exception) {
                    if (running) log("${device.name}: ${e.message ?: e}")
                } finally {
                    releaseWifi()
                }
            }
            // back off while the head unit keeps dropping us, so the phone is not reconnecting nonstop
            val recentGood = System.currentTimeMillis() - lastGoodSession < RECENT_SESSION_MS
            delay = nextReconnectDelay(recentGood, delay)
            Thread.sleep(delay)
        }
    }

    /**
     * Android Auto's Desktop Head Unit (DHU) as a car: `adb forward tcp:5277 tcp:5277`, then
     * `desktop-head-unit --adb=5277`. It speaks AAP straight over TCP, no Bluetooth or Wi-Fi.
     */
    private fun dhuLoop() {
        val server = runCatching { java.net.ServerSocket(DHU_PORT, 1, java.net.InetAddress.getLoopbackAddress()) }
            .onFailure { log("DHU port $DHU_PORT busy (Google Android Auto running?): ${it.message}") }.getOrNull() ?: return
        log("waiting for the Desktop Head Unit on port $DHU_PORT")
        server.use {
            while (running) {
                runCatching {
                    it.accept().use { sock ->
                        sock.soTimeout = 3000
                        log("DHU connected")
                        project(sock)
                    }
                }.onFailure { e -> if (running) log("DHU session: ${e.message ?: e}") }
            }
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
            if (!waitFor(input, 20000)) { log("HU silent for 20 s, reconnecting"); return }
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
                    // keep serving the Bluetooth channel during the session (the HU pings over it)
                    thread(name = "rfcomm-keepalive", isDaemon = true) {
                        runCatching {
                            while (true) {
                                val r = ch.read()
                                if (r.id == WirelessBootstrap.PING_REQUEST) ch.write(WirelessBootstrap.PING_RESPONSE, r.payload)
                                log("RFCOMM during session: id ${r.id} ${r.payload.toHex()}")
                            }
                        }.onFailure { log("RFCOMM keepalive ended: ${it.message}") }
                    }
                    sock.use { project(it) }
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

    /** Runs one AAP session on [sock]: handshake, channels, then the car display until the car disconnects. */
    @Volatile private var lastGoodSession = 0L
    private var sessionStart = 0L

    private fun project(sock: java.net.Socket) {
        sessionStart = System.currentTimeMillis()
        lateinit var session: AapSession
        session = AapSession(sock.getInputStream(), sock.getOutputStream(), ::log, onIdle = { session.sendVersionRequest() })
        var car: CarDisplay? = null
        lateinit var services: AapServices
        services = AapServices(session, ::log, object : AapServices.Listener {
            override fun onHeadUnit(hu: HeadUnit) {
                runCatching { java.io.File(filesDir, "headunit.bin").writeBytes(session.serviceDiscovery ?: ByteArray(0)) }
            }
            override fun onVideoReady(config: HeadUnit.VideoConfig) {
                car?.stop()
                car = CarDisplay(this@CarLinkService, config, services, ::log) { ctx ->
                    MediaHub.start(this@CarLinkService, ::log)
                    CarShell(ctx, ::log).also { shell = it }.root
                }.also { it.start() }
            }
            override fun onAudioReady(sink: HeadUnit.Audio) {
                if (sink.type == 3) {
                    app.glassdrive.audio.CarAudio.start(this@CarLinkService, services, sink, notification(), ::log)
                    MediaHub.start(this@CarLinkService, ::log)
                    android.os.Handler(mainLooper).postDelayed({ runCatching { MediaHub.resumeAutoplay(this@CarLinkService) } }, 1200)
                }
            }
            override fun onVideoFocus(focused: Boolean) { if (focused) car?.keyFrame() }
            override fun onTouch(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {
                val input = services.headUnit?.input
                car?.touch(action, actionIndex, pointers, input?.touchW ?: 0, input?.touchH ?: 0)
            }
            override fun onKey(keycode: Int, down: Boolean, longPress: Boolean) {
                log("key $keycode down=$down")
                // honour the screen's registered back handler (e.g. an open app), on the main thread;
                // handleBack falls back to the launcher when nothing is registered
                if (down && keycode == android.view.KeyEvent.KEYCODE_BACK)
                    android.os.Handler(mainLooper).post { shell?.handleBack() }
            }
            override fun onSensor(type: Int, data: ByteArray) { log("sensor $type: ${data.toHex()}") }
        })
        session.services = services
        try {
            session.run()
        } finally {
            car?.stop()
            app.glassdrive.audio.CarAudio.release() // stops capture, restores phone volume, releases projection
            app.glassdrive.maps.MapsHost.release()
            android.os.Handler(mainLooper).post { shell?.dispose(); shell = null }
            if (System.currentTimeMillis() - sessionStart > 60_000 && session.stage == AapSession.Stage.STREAMING) lastGoodSession = System.currentTimeMillis()
            log("AAP ended at stage ${session.stage}")
        }
    }

    private fun joinWifi(info: WirelessBootstrap.WifiInfo): Network {
        // With Shizuku, join the dongle's Wi-Fi over the shell first. A plain WifiNetworkSpecifier
        // request pops the system "connect to AutoKit-…?" dialog on every drive (and its first scan
        // is often empty); joining via `cmd wifi connect-network` is silent, and the specifier
        // request below then just binds to the already-connected network without a dialog.
        if (app.glassdrive.maps.MapsHost.permitted) {
            val bssid = info.bssid?.let { " -b $it" } ?: ""
            app.glassdrive.maps.MapsHost.shell("cmd wifi connect-network '${info.ssid}' wpa2 '${info.key}'$bssid")
        }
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
        const val DHU_PORT = 5277
        private const val TAG = "GlassDrive"
        const val RECENT_SESSION_MS = 120_000L

        /**
         * Delay before the next reconnect attempt. After a recent good session a short fixed wait
         * (the head unit just blipped); otherwise exponential backoff capped at 30 s so a head unit
         * that keeps refusing us is not hammered. Pure, so the schedule is unit-tested.
         */
        fun nextReconnectDelay(recentGoodSession: Boolean, currentDelay: Long): Long =
            if (recentGoodSession) 5_000L else minOf(currentDelay * 2, 30_000L)
        val history = ArrayList<String>()
        var listener: ((String) -> Unit)? = null

        /** The live car screen while a head unit is connected (main thread only). */
        @Volatile var shell: CarShell? = null

        /** Also written here (debug: `adb shell run-as app.glassdrive cat files/glassdrive.log`). */
        var logFile: java.io.File? = null

        fun log(msg: String) {
            Log.i(TAG, msg)
            logFile?.let { f -> runCatching { f.appendText("${java.time.LocalTime.now().toString().take(12)} $msg\n") } }
            synchronized(history) { history += msg; if (history.size > 500) history.removeAt(0) }
            listener?.invoke(msg)
        }
    }
}
