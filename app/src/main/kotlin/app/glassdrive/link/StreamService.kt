package app.glassdrive.link

import app.glassdrive.audio.AudioLink
import app.glassdrive.audio.PhoneMic
import app.glassdrive.media.MusicAuto
import app.glassdrive.maps.MapsHost
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import app.glassdrive.BuildConfig
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.car.CarState
import app.glassdrive.core.link.Backoff
import app.glassdrive.core.wire.GdProfile
import app.glassdrive.core.wire.PairCode
import app.glassdrive.core.wire.Touch
import app.glassdrive.phone.MainActivity
import app.glassdrive.screen.CarScreen
import app.glassdrive.util.L
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Foreground service for the car link: opens the transport, runs a [PhoneSession], shows the car
 * UI on a [CarScreen] while connected and reconnects with backoff when the link drops.
 */
class StreamService : Service(), PhoneSession.Listener {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: GdApp
    @Volatile private var wanted = false
    @Volatile private var session: PhoneSession? = null
    @Volatile private var screen: CarScreen? = null
    private var p2p: P2pLink? = null
    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    private val backoff = Backoff()
    @Volatile private var connectedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = GdApp.of(this)
        instance = this
        AudioLink.restoreVolume(this)
    }

    /**
     * Adds the media-projection type to the running foreground service, needed for capturing music
     * for the radio (AudioCapture). PROJECT_MEDIA is allowed through Shizuku, so no dialog. false: not possible.
     */
    fun allowAudioCapture(): Boolean = runCatching {
        startForeground(NOTIF_ID, notification(getString(R.string.status_connecting)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        true
    }.onFailure { L.w("audio", "fgs media projection: ${it.javaClass.simpleName}: ${it.message}") }.getOrDefault(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopLink(); stopSelf(); return START_NOT_STICKY }
        startForeground(NOTIF_ID, notification(getString(R.string.status_connecting)), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        // Dongle mode owns the phone's Wi-Fi. Whoever started us directly (the alarm after the Shizuku
        // restart, a sticky restart) is handed to the dongle service (18.12.: both fought over Wi-Fi).
        if (GdApp.of(this).settings.dongleMode) {
            L.i("service", "dongle mode on: handing over to the dongle (${intent?.getStringExtra(EXTRA_REASON)})")
            DongleService.start(this); stopLink(); stopSelf(); return START_NOT_STICKY
        }
        if (!wanted) startLink(intent?.getStringExtra(EXTRA_REASON) ?: "start")
        return START_STICKY
    }

    private fun startLink(reason: String) {
        wanted = true
        L.i("service", "link wanted ($reason)")
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glassdrive:link").apply { acquire(12 * 60 * 60 * 1000L) }
        worker = thread(name = "gd-link") { linkLoop() }
        main.post(ticker)
    }

    private fun linkLoop() {
        var lastLink = SystemClock.elapsedRealtime()
        while (wanted) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                Status.set(Status.State.CONNECTING, describeTransport())
                val conn = openConnBoth()
                Status.set(Status.State.HANDSHAKE, conn.kind)
                val s = PhoneSession(conn, app.settings.pairCode, phoneInfo(), this)
                session = s
                Status.connectMs = SystemClock.elapsedRealtime() - t0
                s.run()   // blocks until the connection ends
            } catch (e: Exception) {
                L.w("service", "connect failed", e)
                Status.set(Status.State.WAITING, e.message ?: e.javaClass.simpleName)
            }
            session = null
            AudioLink.stop(this, keepMuted = true)
            PhoneMic.off()
            MusicAuto.disconnected(this)
            // Reset backoff if we had a successful connection recently (< 30 s ago)
            // This handles radio restarts: the phone should retry quickly, not wait for long backoff
            if (connectedAt > 0 && SystemClock.elapsedRealtime() - connectedAt < 30_000) {
                backoff.reset()
            }
            if (connectedAt > 0) lastLink = SystemClock.elapsedRealtime()
            connectedAt = 0
            if (!wanted) break
            // No radio for a while: stop instead of probing forever. Every Wi-Fi Direct join pulls the
            // phone's Wi-Fi away from wireless Android Auto (Paul 17.12.: AA did not connect in the car
            // while GlassDrive kept retrying). Radio presence / USB / the app start it again.
            if (SystemClock.elapsedRealtime() - lastLink > GIVE_UP_MS && AccessoryConn.find(this) == null) {
                L.i("service", "no radio for ${GIVE_UP_MS / 1000} s - stopping")
                Status.set(Status.State.IDLE, getString(R.string.status_no_radio))
                main.post { stopLink(); stopSelf() }
                break
            }
            val d = backoff.next()
            Status.retryInMs = d
            L.i("service", "retry in $d ms")
            sleepWhileWanted(d)
        }
        Status.set(Status.State.IDLE, "")
    }

    private fun sleepWhileWanted(ms: Long) {
        val end = SystemClock.elapsedRealtime() + ms
        while (wanted && SystemClock.elapsedRealtime() < end) Thread.sleep(100)
    }

    private fun describeTransport(): String {
        val acc = AccessoryConn.find(this)
        if (acc != null) return "USB"
        val hasLan = app.settings.lanHost.isNotEmpty()
        val hasP2p = PairCode.isValid(app.settings.pairCode)
        return when {
            hasLan && hasP2p -> "WLAN + Wi-Fi Direct"
            hasLan -> "WLAN ${app.settings.lanHost}"
            hasP2p -> "Wi-Fi Direct"
            else -> "?"
        }
    }

    /** Try USB first, then LAN and P2P in parallel; return the first that connects. */
    private fun openConnBoth(): Conn {
        p2pLost = false
        // USB is fastest if available
        val acc = AccessoryConn.find(this)
        if (acc != null) {
            try {
                return AccessoryConn.open(this, acc)
            } catch (e: Exception) {
                L.w("service", "USB failed, trying wireless", e)
            }
        }
        
        // Try LAN and P2P in parallel
        val decided = java.util.concurrent.atomic.AtomicBoolean(false)
        val results = object : java.util.ArrayList<Pair<Conn?, Exception?>>() {
            override fun add(element: Pair<Conn?, Exception?>): Boolean = synchronized(this) {
                if (decided.get()) { element.first?.close(); true } else super.add(element)
            }
        }
        val threads = mutableListOf<Thread>()
        
        // LAN thread
        if (app.settings.lanHost.isNotEmpty()) {
            val t = thread(name = "gd-lan") {
                try {
                    val conn = Lan.open(this, app.settings.lanHost, app.settings.lanPort)
                    results.add(Pair(conn, null))
                } catch (e: Exception) {
                    results.add(Pair(null, e))
                }
            }
            threads.add(t)
        }
        
        // P2P thread
        if (PairCode.isValid(app.settings.pairCode)) {
            val t = thread(name = "gd-p2p") {
                try {
                    val link = p2p ?: P2pLink(this).also { p2p = it }
                    val conn = link.connect(app.settings.pairCode)
                    Status.p2pJoinMs = link.lastJoinMs
                    results.add(Pair(conn, null))
                    if (p2pLost) { L.i("p2p", "joined after another transport won: leaving"); link.close(); if (p2p === link) p2p = null }
                } catch (e: Exception) {
                    results.add(Pair(null, e))
                }
            }
            threads.add(t)
        }

        // NSD-discovered WLAN: with no host configured by hand, find the radio on the local network
        // (it registers _glassdrive._tcp) and connect over LAN — the reliable path when Wi-Fi Direct
        // fails, e.g. a home WLAN that keeps flipping DFS channels. The pair code logs in either way.
        if (app.settings.lanHost.isEmpty() && PairCode.isValid(app.settings.pairCode)) {
            val tn = thread(name = "gd-nsd") {
                try {
                    val found = NsdDiscovery.find(this)
                    if (found != null) {
                        val (addr, port) = found
                        results.add(Pair(Lan.open(this, addr.hostAddress, port), null))
                    } else {
                        results.add(Pair(null, IOException("nsd: no radio on the network")))
                    }
                } catch (e: Exception) {
                    results.add(Pair(null, e))
                }
            }
            threads.add(tn)
        }

        if (threads.isEmpty()) throw IOException(getString(R.string.err_not_set_up))
        
        // Wait for first successful connection (max 25 s). If every probe already answered with
        // an error nothing can win anymore – stop early so the backoff retry can reach a radio
        // that came up in between, instead of burning the whole deadline.
        val deadline = SystemClock.elapsedRealtime() + 25_000
        var winner: Conn? = null
        var allAnswered = false

        while (SystemClock.elapsedRealtime() < deadline && winner == null && !allAnswered) {
            Thread.sleep(100)
            synchronized(results) {
                winner = results.firstOrNull { it.first != null }?.first
                if (winner == null && results.size >= threads.size) allAnswered = true
            }
        }
        
        // Do not wait for the losing probes: the radio drops a socket that stays silent for 5 s,
        // so the winner must log in right away. Connections that arrive later are closed, otherwise
        // the radio would take them as a new phone and drop the winner.
        val errors = synchronized(results) {
            decided.set(true)
            results.forEach { (c, _) -> if (c != null && c !== winner) c.close() }
            p2pLost = winner != null && winner.kind != "Wi-Fi Direct"
            results.mapNotNull { it.second }.joinToString()
        }
        leaveP2pIfLost()
        return winner ?: throw IOException("no transport connected: $errors")
    }

    /** Another transport won: staying in the Wi-Fi Direct group would make the phone's Wi-Fi chip hop
     *  between two channels (home WLAN 5500 MHz, group 2442 MHz) - measured 17.12.: ping 91 ms, touch 180 ms. */
    @Volatile private var p2pLost = false

    private fun leaveP2pIfLost() {
        if (!p2pLost) return
        p2p?.let { L.i("p2p", "other transport won: leaving the group"); it.close() }
        p2p = null
    }

    private fun phoneInfo() = mapOf(
        "name" to Build.MODEL, "maker" to Build.MANUFACTURER, "android" to Build.VERSION.RELEASE,
        "sdk" to "${Build.VERSION.SDK_INT}", "app" to BuildConfig.VERSION_NAME,
    )

    // ------------------------------------------------------------------ session callbacks

    private val radioLock by lazy { RadioLock(this) }

    override fun onReady(s: PhoneSession, profile: GdProfile, radio: Map<String, String>) {
        connectedAt = SystemClock.elapsedRealtime()
        if (s.kind != "USB" && s.kind != "adb") radioLock.hold()
        main.post { CarState.onRadio(radio) }
        Status.set(Status.State.STREAMING, "${s.kind}: ${radio["name"] ?: "Radio"}")
        AudioLink.start(this, s, radio)
        PhoneMic.on()
        MusicAuto.connected(this)
        updateNotification(getString(R.string.status_connected, radio["name"] ?: "Radio"))
        main.post { showScreen(s, profile) }
    }

    private fun showScreen(s: PhoneSession, profile: GdProfile) {
        screen?.release()
        screen = null
        if (!s.isOpen || !CarState.visible) return
        val sc = CarScreen(this, profile, s, contentFactory)
        screen = sc
        s.sendControl("t" to "stream", "enc" to sc.encoderName, "lowLatency" to (if (sc.lowLatency) 1 else 0),
            "w" to profile.width, "h" to profile.height, "fps" to profile.fps, "kbps" to sc.rate.kbps)
    }

    override fun onTouch(t: Touch) { screen?.touch(t) }

    override fun onKey(code: Int, action: Int) { main.post { CarState.onKey(this, code, action) } }

    override fun onControl(m: Map<String, String>) {
        when (m["t"]) {
            "profile" -> GdProfile.fromKv(m)?.let { p ->
                L.i("service", "new profile ${p.width}x${p.height} ${p.dpi} dpi")
                val s = session ?: return
                main.post { showScreen(s, p) }
            }
            "keyframe" -> screen?.keyFrame()
            "visible" -> {
                val v = m["v"] == "1"
                main.post {
                    if (CarState.visible == v) return@post
                    CarState.visible = v
                    val s = session
                    if (!v) { screen?.release(); screen = null }
                    else if (s != null) showScreen(s, GdProfile.fromKv(s.radio) ?: return@post)
                }
            }
            else -> main.post { CarState.onControl(m) }
        }
    }

    override fun onCongestion() { screen?.congestion() }

    override fun onClosed(reason: String) {
        L.i("service", "session closed: $reason")
        radioLock.release()
        Status.set(Status.State.WAITING, reason)
        updateNotification(getString(R.string.status_waiting))
        main.post { screen?.release(); screen = null; MapsHost.release() }   // phone apps go back to the phone
    }

    private val ticker = object : Runnable {
        var n = 0
        override fun run() {
            if (!wanted) return
            screen?.tick()
            val s = session; val sc = screen
            if (s != null && sc != null && ++n % 2 == 0) {
                s.sendControl("t" to "phonestats", "kbps" to sc.rate.kbps, "sent" to s.framesSent, "dropped" to s.framesDropped,
                    "encFrames" to sc.encodedFrames, "rtt" to s.rtt.median().let { if (it.isNaN()) "" else "%.0f".format(it) })
            }
            Status.session = s; Status.screen = sc
            main.postDelayed(this, 1_000)
        }
    }

    // ------------------------------------------------------------------ lifecycle

    private fun stopLink() {
        wanted = false
        AudioLink.stop(this)
        PhoneMic.off()
        radioLock.release()
        session?.close()
        main.removeCallbacks(ticker)
        main.post { screen?.release(); screen = null }
        p2p?.close(); p2p = null
        runCatching { wake?.release() }
    }

    override fun onDestroy() {
        stopLink()
        instance = null
        Status.set(Status.State.IDLE, "")
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_link), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, StreamService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_car)
            .setContentTitle("GlassDrive")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_stop), stop).build())
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) =
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))

    companion object {
        const val ACTION_STOP = "app.glassdrive.STOP"
        /** Give up after this long without any radio (see linkLoop). */
        const val GIVE_UP_MS = 3 * 60_000L
        const val EXTRA_REASON = "reason"
        private const val CHANNEL = "link"
        private const val NOTIF_ID = 1
        @Volatile var instance: StreamService? = null; private set

        /** The car UI; replaced by the real one in CarUi. */
        var contentFactory: (Context) -> View = { app.glassdrive.car.CarUi.create(it) }

        fun start(ctx: Context, reason: String) {
            // Dongle mode owns the phone's Wi-Fi: the GdWire transports would fight it (Issue #34).
            if (GdApp.of(ctx).settings.dongleMode) { DongleService.start(ctx); return }
            ctx.startForegroundService(Intent(ctx, StreamService::class.java).putExtra(EXTRA_REASON, reason))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, StreamService::class.java).setAction(ACTION_STOP))
        }
    }
}
