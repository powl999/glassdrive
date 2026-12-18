package app.glassdrive.link

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import app.glassdrive.R
import app.glassdrive.audio.CarAudio
import app.glassdrive.car.CarDisplay
import app.glassdrive.car.CarState
import app.glassdrive.car.CarUi
import app.glassdrive.core.wire.GdWire
import app.glassdrive.maps.MapsHost
import app.glassdrive.phone.MainActivity
import app.glassdrive.protocol.AapServices
import app.glassdrive.protocol.AapSession
import app.glassdrive.protocol.HeadUnit
import app.glassdrive.protocol.WirelessBootstrap
import app.glassdrive.util.L
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Delay before the next reconnect attempt. After a recent good session a short fixed wait (the
 * head unit just blipped); otherwise exponential backoff capped at 30 s so a head unit that keeps
 * refusing us is not hammered. Pure, so the schedule is unit-tested.
 */
internal fun nextReconnectDelay(recentGoodSession: Boolean, currentDelay: Long): Long =
    if (recentGoodSession) 5_000L else minOf(currentDelay * 2, 30_000L)

/**
 * Dongle mode (Paul 17.12., Issue #34): GlassDrive runs over the Carlinkit dongle at the radio —
 * Handy → Dongle → Radio — and replaces wireless Android Auto. Waits for the head unit on the AA
 * RFCOMM service, joins its Wi-Fi, opens TCP, runs the AAP handshake (the v1 protocol module,
 * ported 1:1) and then projects the v2 car UI through CarDisplay/AapServices, with the phone's
 * media capture streaming into the head unit's audio sink.
 *
 * While settings.dongleMode is on, this service owns the phone's Wi-Fi, so StreamService (the
 * GdWire path) must stay off — StreamService.start() routes here instead (joining the dongle's
 * Wi-Fi pulls the phone away from every other network, measured 17.12.: ping 1.6 s). Google's
 * Android Auto owns the same RFCOMM service and must be off; [applyGoogleAa] switches it through
 * Shizuku when available, otherwise the notification tells Paul to switch it by hand.
 */
@Suppress("DEPRECATION")
class DongleService : Service() {

    private var serverSocket: BluetoothServerSocket? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val radioLock by lazy { RadioLock(this) }
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val guard = applyGoogleAa(this, true)   // AA must not grab the RFCOMM service first
        startForeground(1, notification(guard ?: "Verbinde mit dem Dongle …"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (!running) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "GlassDrive:dongle").apply { setReferenceCounted(false) }   // held only while the car is connected (battery at home)
            CarAudio.restorePhone(this)   // after a crash mid-drive
            running = true
            Status.set(Status.State.CONNECTING, "Dongle (AAP)")
            registerReceiver(aclReceiver, android.content.IntentFilter(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED))
            thread(name = "dongle") { listenLoop() }
            thread(name = "dhu-link") { dhuLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { unregisterReceiver(aclReceiver) }
        synchronized(wake) { woken = true; wake.notifyAll() }
        runCatching { serverSocket?.close() }
        releaseWifi()
        wakeLock?.let { runCatching { if (it.isHeld) it.release() } }
        wakeLock = null
        Status.set(Status.State.IDLE, "")
        L.i("dongle", "service stopped")
        super.onDestroy()
    }

    /**
     * The head unit offers the AA RFCOMM service; the phone connects to it once Bluetooth (HFP)
     * is up. Tries every bonded device that looks like a head unit, every few seconds.
     */
    @SuppressLint("MissingPermission")
    private fun listenLoop() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val uuid = UUID.fromString(WirelessBootstrap.SERVICE_UUID)
        L.i("dongle", "looking for a head unit offering ${WirelessBootstrap.SERVICE_UUID}")
        var delay = 2500L
        while (running) {
            val bonded = try { adapter.bondedDevices } catch (e: SecurityException) {
                L.w("dongle", "no BLUETOOTH_CONNECT permission, retrying"); Thread.sleep(5000); continue
            }
            val candidates = bonded.filter { d ->
                d.uuids?.any { it.uuid == uuid } == true || d.name?.contains("auto", ignoreCase = true) == true
            }
            for (device in candidates) {
                if (!running) break
                try {
                    val bt = device.createRfcommSocketToServiceRecord(uuid)
                    runCatching { adapter.cancelDiscovery() }   // needs BLUETOOTH_SCAN; we never scan, so optional
                    btBusy = true
                    bt.connect()
                    wakeLock?.acquire(4 * 3_600_000L)
                    L.i("dongle", "RFCOMM connected: ${device.name} ${device.address}")
                    preJoin(device.name ?: "")
                    Status.set(Status.State.HANDSHAKE, "Dongle: ${device.name ?: "Auto"}")
                    bt.use { bootstrap(WirelessBootstrap.Channel(it.inputStream, it.outputStream), it.inputStream, device.name ?: "") }
                    delay = 2500L
                } catch (e: Exception) {
                    if (running) L.w("dongle", "${device.name}: ${e.message ?: e}")
                } finally {
                    btBusy = false
                    releaseWifi()
                    wakeLock?.let { runCatching { if (it.isHeld) it.release() } }
                }
            }
            // back off while the head unit keeps dropping us, so the phone is not reconnecting nonstop
            val recentGood = System.currentTimeMillis() - lastGoodSession < RECENT_SESSION_MS
            delay = nextReconnectDelay(recentGood, delay)
            Status.retryInMs = delay
            synchronized(wake) { if (!woken) wake.wait(delay); woken = false }
        }
    }

    /**
     * Android Auto's Desktop Head Unit (DHU) as a car: `adb forward tcp:5277 tcp:5277`, then
     * `desktop-head-unit --adb=5277`. It speaks AAP straight over TCP, no Bluetooth or Wi-Fi —
     * the PC bench for testing without the dongle in the car.
     */
    private fun dhuLoop() {
        val server = runCatching { java.net.ServerSocket(DHU_PORT, 1, java.net.InetAddress.getLoopbackAddress()) }
            .onFailure { L.w("dongle", "DHU port $DHU_PORT busy (Google Android Auto running?): ${it.message}") }.getOrNull() ?: return
        server.use {
            while (running) {
                runCatching {
                    it.accept().use { sock ->
                        sock.soTimeout = 3000
                        project(sock)
                    }
                }.onFailure { e -> if (running) L.w("dongle", "DHU session: ${e.message ?: e}") }
            }
        }
    }

    private fun bootstrap(ch: WirelessBootstrap.Channel, input: java.io.InputStream, hu: String) {
        var target: WirelessBootstrap.Target? = null
        var versionDone = false
        var infoRequested = false
        var asks = 0
        while (true) {
            // 18.12.: the dongle often stays silent after RFCOMM (no version request): ask after 1.5 s
            if (!infoRequested && !waitFor(input, if (versionDone) 1000 else 1500)) {
                L.i("dongle", "HU silent, asking for Wi-Fi info")
                ch.write(WirelessBootstrap.INFO_REQUEST); infoRequested = true
                continue
            }
            // 18.12.: after a start request the dongle sometimes never answers the info request.
            // Ask once more; then go on with the Wi-Fi data it gave last time (its hotspot is fixed).
            val t0 = target
            if ((t0 != null || infoRequested) && !waitFor(input, if (cachedInfo(hu) != null) 1500 else 4000)) {
                val cached = cachedInfo(hu)
                asks++
                if (asks == 1 || cached == null) {
                    if (asks > 4) { L.i("dongle", "HU silent, reconnecting"); return }
                    L.i("dongle", "HU silent, asking for Wi-Fi info again")
                    ch.write(WirelessBootstrap.INFO_REQUEST); continue
                }
                L.i("dongle", "HU silent: using the Wi-Fi data of the last session")
                connectAndProject(ch, cached, t0, fromCache = true); return
            }
            if (!waitFor(input, 20000)) { L.i("dongle", "HU silent for 20 s, reconnecting"); return }
            val m = ch.read()
            when (m.id) {
                WirelessBootstrap.START_REQUEST -> {
                    target = WirelessBootstrap.parseStart(m.payload)
                    L.i("dongle", "HU start request: $target")
                    // Google's order: answer the start request at once, then ask for Wi-Fi info
                    ch.write(WirelessBootstrap.START_RESPONSE, WirelessBootstrap.startResponse(target))
                    if (!infoRequested) { ch.write(WirelessBootstrap.INFO_REQUEST); infoRequested = true }
                }
                WirelessBootstrap.INFO_RESPONSE -> {
                    val info = WirelessBootstrap.parseInfo(m.payload)
                    L.i("dongle", "HU Wi-Fi: ssid=${info.ssid} key=${info.key.length} chars bssid=${info.bssid} security=${info.securityMode} ap=${info.apType}")
                    saveInfo(hu, info)
                    connectAndProject(ch, info, target)
                    return
                }
                WirelessBootstrap.VERSION_REQUEST -> {
                    ch.write(WirelessBootstrap.VERSION_RESPONSE, WirelessBootstrap.versionResponse())
                    versionDone = true
                }
                WirelessBootstrap.PING_REQUEST -> ch.write(WirelessBootstrap.PING_RESPONSE, m.payload)
                else -> L.i("dongle", "RFCOMM message ${m.id}: ${m.payload.toHex()}")
            }
        }
    }

    /** Joins the head unit's Wi-Fi, opens TCP (with retries: the dongle's server may not listen yet, 18.12. ECONNREFUSED) and runs AAP. */
    private fun connectAndProject(ch: WirelessBootstrap.Channel, info: WirelessBootstrap.WifiInfo, target: WirelessBootstrap.Target?, fromCache: Boolean = false) {
        val network = joinWifi(info, target)
        val t = target ?: WirelessBootstrap.Target(gateway(network), 54321)
        L.i("dongle", "Wi-Fi joined, connecting TCP ${t.ip}:${t.port}")
        VpnPause.clear(this)   // 19.12.: Tailscale refused the dongle socket (EPERM)
        var sock: java.net.Socket? = null
        // The dongle refuses until the radio app has opened it; at car start the radio boots slower than
        // the dongle, so keep trying on the joined Wi-Fi for up to 45 s (connects ~1.5 s after the radio is up)
        val giveUp = System.currentTimeMillis() + 45_000
        val loopStart = System.currentTimeMillis()
        var attempt = 0
        while (sock == null) {
            attempt++
            // Tailscale can come back on during the attempts (reconnect): EPERM then, pause it again
            val s = try { network.socketFactory.createSocket() } catch (e: java.net.SocketException) {
                if (e.message?.contains("EPERM") == true && attempt <= 3 && VpnPause.clear(this)) continue
                throw e
            }
            try { s.connect(InetSocketAddress(t.ip, t.port), 5000); sock = s }
            catch (e: java.io.IOException) {
                runCatching { s.close() }
                // the dongle restarted (the radio app opening it resets it): this RFCOMM is dead, start over at once
                if (aclAt > loopStart) { L.i("dongle", "dongle restarted, reconnecting"); throw e }
                if (System.currentTimeMillis() > giveUp || !running) {
                    // dongle powered but no radio behind it (PC, workshop): stop joining its Wi-Fi for a while
                    if (fromCache) { cacheOffUntil = System.currentTimeMillis() + 120_000; L.i("dongle", "no radio behind the dongle for 45 s, waiting for it to answer") }
                    throw e
                }
                if (attempt == 1 || attempt % 10 == 0) L.i("dongle", "TCP attempt $attempt: ${e.message}, retrying")
                Thread.sleep(1500)
            }
        }
        val conn = sock ?: return
        conn.soTimeout = 3000
        if (target == null) ch.write(WirelessBootstrap.START_RESPONSE, WirelessBootstrap.startResponse(t))
        ch.write(WirelessBootstrap.CONNECT_STATUS, WirelessBootstrap.connectStatus())
        L.i("dongle", "TCP connected, starting AAP")
        VpnPause.connected()
        Status.set(Status.State.HANDSHAKE, "Dongle: ${t.ip}:${t.port}")
        // keep serving the Bluetooth channel during the session (the HU pings over it)
        thread(name = "rfcomm-keepalive", isDaemon = true) {
            runCatching {
                while (true) {
                    val r = ch.read()
                    if (r.id == WirelessBootstrap.PING_REQUEST) ch.write(WirelessBootstrap.PING_RESPONSE, r.payload)
                }
            }.onFailure { L.i("dongle", "RFCOMM keepalive ended: ${it.message}") }
        }
        conn.use { project(it) }
    }

    private fun prefs() = getSharedPreferences("dongle", MODE_PRIVATE)

    /** Last Wi-Fi data per head unit (its hotspot does not change); stays on the phone, never logged. */
    private fun saveInfo(hu: String, i: WirelessBootstrap.WifiInfo) = prefs().edit()
        .putString("$hu.ssid", i.ssid).putString("$hu.key", i.key).putString("$hu.bssid", i.bssid)
        .putLong("$hu.sec", i.securityMode).putLong("$hu.ap", i.apType).apply()

    @Volatile private var cacheOffUntil = 0L

    private fun cachedInfo(hu: String): WirelessBootstrap.WifiInfo? {
        if (System.currentTimeMillis() < cacheOffUntil) return null
        val p = prefs()
        val ssid = p.getString("$hu.ssid", null) ?: return null
        val key = p.getString("$hu.key", null) ?: return null
        return WirelessBootstrap.WifiInfo(ssid, key, p.getString("$hu.bssid", null), p.getLong("$hu.sec", 8), p.getLong("$hu.ap", 0))
    }

    @Volatile private var lastGoodSession = 0L
    private var sessionStart = 0L

    /** Runs one AAP session on [sock]: handshake, channels, then the car display until the car disconnects. */
    private fun project(sock: java.net.Socket) {
        sessionStart = System.currentTimeMillis()
        lateinit var session: AapSession
        session = AapSession(sock.getInputStream(), sock.getOutputStream(), ::log, onIdle = { session.sendVersionRequest() }, silenceLimitMs = 5_000)
        currentSock = sock
        var car: CarDisplay? = null
        lateinit var services: AapServices
        services = AapServices(session, ::log, object : AapServices.Listener {
            override fun onHeadUnit(hu: HeadUnit) {
                runCatching { java.io.File(filesDir, "headunit.bin").writeBytes(session.serviceDiscovery ?: ByteArray(0)) }
            }
            override fun onVideoReady(config: HeadUnit.VideoConfig) {
                car?.stop()
                car = CarDisplay(this@DongleService, config, services, ::log) { ctx -> CarUi.create(ctx) }.also { it.start() }
                Status.set(Status.State.STREAMING, "Dongle: ${config.width}x${config.height}")
            }
            override fun onAudioReady(sink: HeadUnit.Audio) {
                if (sink.type == 3) CarAudio.start(this@DongleService, services, sink, notification("GlassDrive am Auto (Dongle)"), ::log)
            }
            override fun onVideoFocus(focused: Boolean) { if (focused) car?.keyFrame() }
            override fun onTouch(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {
                val input = services.headUnit?.input
                car?.touch(action, actionIndex, pointers, input?.touchW ?: 0, input?.touchH ?: 0)
            }
            override fun onKey(keycode: Int, down: Boolean, longPress: Boolean) {
                // same routing as the GdWire path: the car shell handles radio keys and back
                Handler(Looper.getMainLooper()).post { CarState.onKey(this@DongleService, keycode, if (down) GdWire.KEY_DOWN else GdWire.KEY_UP) }
            }
            override fun onSensor(type: Int, data: ByteArray) { L.i("dongle", "sensor $type: ${data.toHex()}") }
        })
        session.services = services
        // tuning without a rebuild: files/tune = "win=N fps=M" (adb push), for latency/frame-rate tests
        runCatching {
            val t = java.io.File(getExternalFilesDir(null), "tune").takeIf { it.exists() }?.readText().orEmpty()
            // the dongle declares max_unacked 1 but takes 2 frames in flight fine (PC 18.12.: 60 fps, no drops, acks 12–20 ms)
            services.extraVideoWindow = Regex("""win=(\d+)""").find(t)?.groupValues?.get(1)?.toInt()?.coerceIn(0, 4) ?: 1
            CarDisplay.maxFps = Regex("""fps=(\d+)""").find(t)?.groupValues?.get(1)?.toInt()?.coerceIn(15, 60) ?: 60
            if (t.isNotBlank()) L.i("dongle", "tune: ${t.trim()}")
        }
        radioLock.hold()   // the dongle's Wi-Fi must not enter power save mid-stream
        // 18.12.: the dongle once opened audio but never the video channel (sound, black screen);
        // only a new session cures that, and the phone cannot open channels itself
        thread(name = "dongle-video-watch", isDaemon = true) {
            Thread.sleep(8000)
            if (car == null && !sock.isClosed) {
                L.w("dongle", "no video channel 8 s after start (stage ${session.stage}), reconnecting")
                runCatching { sock.close() }
            }
        }
        try {
            session.run()
        } finally {
            car?.stop()
            CarAudio.release()   // stops capture, restores phone volume, releases projection
            MapsHost.release()   // phone apps go back to the phone
            radioLock.release()
            if (System.currentTimeMillis() - sessionStart > 60_000 && session.stage == AapSession.Stage.STREAMING) lastGoodSession = System.currentTimeMillis()
            Status.set(Status.State.WAITING, "Dongle: AAP ended at ${session.stage}")
            L.i("dongle", "AAP ended at stage ${session.stage}")
        }
    }

    /** Waits for the Wi-Fi network the shell joined and keeps it wanted until [releaseWifi]. */
    private fun holdJoinedWifi(target: WirelessBootstrap.Target?): Network {
        val cm = getSystemService(ConnectivityManager::class.java)
        val result = CompletableFuture<Network>()
        val prefix = target?.ip?.substringBeforeLast('.')?.plus(".")
        fun check(n: Network) {
            val lp = cm.getLinkProperties(n) ?: return
            val caps = cm.getNetworkCapabilities(n) ?: return
            val v4 = lp.linkAddresses.mapNotNull { it.address.hostAddress }.filter { '.' in it }
            val ok = if (prefix != null) v4.any { it.startsWith(prefix) }
                     else v4.isNotEmpty() && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (ok) result.complete(n)
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check(network)
            override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) = check(network)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check(network)
            // car switched off: the dongle's Wi-Fi vanishes; end the session now (music pauses at once)
            // instead of waiting for the read timeout
            override fun onLost(network: Network) {
                if (result.isDone && runCatching { result.get() }.getOrNull() == network) {
                    L.i("dongle", "dongle Wi-Fi lost, ending the session")
                    runCatching { currentSock?.close() }
                }
            }
        }
        wifiCallback = cb
        cm.requestNetwork(request, cb)
        return result.get(60, TimeUnit.SECONDS)
    }

    @Volatile private var currentSock: java.net.Socket? = null
    @Volatile private var aclAt = 0L
    @Volatile private var btBusy = false
    private val wake = Object()
    private var woken = false

    /** Car switched on: the dongle's Bluetooth connects to the phone; try at once instead of after the backoff. */
    private val aclReceiver = object : android.content.BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: Context, i: Intent) {
            val d = i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java) ?: return
            val name = runCatching { d.name }.getOrNull() ?: return
            if (!name.contains("auto", ignoreCase = true)) return
            aclAt = System.currentTimeMillis()
            // the dongle came up on its own (not our connect): the radio just started it, use the cached Wi-Fi again
            if (!btBusy) cacheOffUntil = 0
            L.i("dongle", "Bluetooth connected: $name, trying now")
            synchronized(wake) { woken = true; wake.notifyAll() }
        }
    }

    @Volatile private var preJoined: String? = null
    @Volatile private var preJoinedAt = 0L

    /** Joins the dongle's Wi-Fi with last session's data right after RFCOMM, while the bootstrap runs (~5 s saved). */
    private fun preJoin(hu: String) {
        preJoined = null
        val c = cachedInfo(hu) ?: return
        if (!MapsHost.permitted) return
        val bssid = c.bssid?.let { " -b $it" } ?: ""
        MapsHost.shell("cmd wifi connect-network '${c.ssid}' wpa2 '${c.key}'$bssid"); joinedSsid = c.ssid
        preJoined = c.ssid; preJoinedAt = System.currentTimeMillis()
        L.i("dongle", "pre-joining the dongle's Wi-Fi")
    }

    private fun joinWifi(info: WirelessBootstrap.WifiInfo, target: WirelessBootstrap.Target?): Network {
        // With Shizuku, join the dongle's Wi-Fi over the shell first. A plain WifiNetworkSpecifier
        // request pops the system "connect to AutoKit-…?" dialog on every drive (and its first scan
        // is often empty); joining via `cmd wifi connect-network` is silent, and the specifier
        // request below then just binds to the already-connected network without a dialog.
        if (MapsHost.permitted) {
            val bssid = info.bssid?.let { " -b $it" } ?: ""
            if (preJoined != info.ssid || System.currentTimeMillis() - preJoinedAt > 10_000) { MapsHost.shell("cmd wifi connect-network '${info.ssid}' wpa2 '${info.key}'$bssid"); joinedSsid = info.ssid }
            // the dongle's Wi-Fi has no internet: keep Android from switching back to a saved network
            // with internet mid-drive (18.12.: home Wi-Fi took over after 18 s, CMD_UNWANTED_NETWORK)
            MapsHost.shell("cmd wifi set-network-selection-config enabled enabled -a 2"); selectionPinned = true
            // No specifier request on top (18.12.): Android served it with a SECOND station connecting to
            // the same dongle after ~20 s, which knocked the running session off. Instead hold the
            // shell-joined network with a plain Wi-Fi request, picked by its subnet / missing internet.
            return holdJoinedWifi(target)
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

    @Volatile private var selectionPinned = false

    private fun releaseWifi() {
        VpnPause.sessionEnded(this)
        if (selectionPinned && MapsHost.permitted) { MapsHost.shell("cmd wifi set-network-selection-config enabled enabled -a 0"); selectionPinned = false }
        wifiCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        wifiCallback = null
        // leave the dongle's Wi-Fi after the session (18.12.: the phone stayed on AutoKit-… without
        // internet until the dongle was unplugged); the next session joins again via preJoin/joinWifi
        val ssid = joinedSsid
        if (ssid != null && MapsHost.permitted) {
            joinedSsid = null; preJoined = null
            val q = ssid.replace("'", "")
            MapsHost.shell("for id in \$(cmd wifi list-networks | awk -v s='$q' '\$2==s{print \$1}'); do cmd wifi forget-network \$id; done")
        }
    }
    @Volatile private var joinedSsid: String? = null

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_link), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DongleService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_car)
            .setContentTitle("GlassDrive")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_stop), stop).build())
            .setOngoing(true)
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
        const val ACTION_STOP = "app.glassdrive.DONGLE_STOP"
        const val DHU_PORT = 5277
        private const val GEARHEAD = "com.google.android.projection.gearhead"
        const val RECENT_SESSION_MS = 120_000L
        private const val CHANNEL = "link"

        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, DongleService::class.java)) }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, DongleService::class.java).setAction(ACTION_STOP)) }

        /**
         * Google's Android Auto must stay off while the dongle mode is on: it owns the same RFCOMM
         * service (same UUID) and two apps fighting over it break the session. With Shizuku this
         * disables (on) / enables (off) the package; without Shizuku Paul switches it by hand and
         * the notification says so. Returns a hint for the notification when something is missing,
         * null when everything is fine or nothing had to be done.
         */
        fun applyGoogleAa(ctx: Context, on: Boolean): String? {
            val installed = runCatching { ctx.packageManager.getPackageInfo(GEARHEAD, 0) }.isSuccess
            if (!installed) return null
            if (!MapsHost.permitted) return if (on) "Google Android Auto läuft noch – Shizuku aus, manuell deaktivieren." else null
            return try {
                val out = MapsHost.shellSync(if (on) "pm disable-user --user 0 $GEARHEAD" else "pm enable $GEARHEAD")
                L.i("dongle", "google aa ${if (on) "off" else "on"}: $out")
                null
            } catch (e: Exception) {
                L.w("dongle", "google aa guard failed", e)
                if (on) "Dongle-Guard fehlgeschlagen: ${e.message}" else null
            }
        }

        fun log(msg: String) = L.i("dongle", msg)
    }
}