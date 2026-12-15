package app.glassdrive.link

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import app.glassdrive.core.wire.GdWire
import app.glassdrive.core.wire.PairCode
import app.glassdrive.util.L
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Wi-Fi Direct client. The radio runs a group (owner) with a name and passphrase derived from the
 * pairing code; we join it like a known network, which needs no dialog on either side
 * (WifiP2pConfig with network name + passphrase, Android 10+). The phone's normal Wi-Fi
 * connection (home WLAN, or the dongle for wireless Android Auto) stays as it is if the chip can
 * do both at once, and mobile data stays the default network.
 */
class P2pLink(private val ctx: Context) {
    private val mgr = ctx.getSystemService(WifiP2pManager::class.java) ?: throw IOException("no Wi-Fi Direct")
    private val thread = HandlerThread("gd-p2p").apply { start() }
    private val handler = Handler(thread.looper)
    private var channel: WifiP2pManager.Channel? = null
    @Volatile private var info: WifiP2pInfo? = null
    @Volatile private var group: WifiP2pGroup? = null
    private var formed = CountDownLatch(1)
    var lastJoinMs = 0L
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) return
            val inf = i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
            val g = i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP, WifiP2pGroup::class.java)
            info = inf; group = g
            L.i("p2p", "connection changed: formed=${inf?.groupFormed} owner=${inf?.isGroupOwner} go=${inf?.groupOwnerAddress?.hostAddress} iface=${g?.`interface`} freq=${g?.frequency}")
            if (inf?.groupFormed == true && !inf.isGroupOwner) formed.countDown()
        }
    }

    init {
        ctx.registerReceiver(receiver, IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION), Context.RECEIVER_NOT_EXPORTED)
        channel = mgr.initialize(ctx, thread.looper) { L.w("p2p", "channel lost") }
    }

    /** Joins the radio's group (blocking, up to [timeoutMs]) and opens TCP to the group owner. */
    @SuppressLint("MissingPermission")
    fun connect(code: String, timeoutMs: Long = 20_000): SocketConn {
        val ch = channel ?: throw IOException("p2p channel")
        val name = PairCode.networkName(code)
        val t0 = SystemClock.elapsedRealtime()
        if (!alreadyIn(name)) {
            formed = CountDownLatch(1)
            val cfg = WifiP2pConfig.Builder()
                .setNetworkName(name)
                .setPassphrase(PairCode.passphrase(code))
                .enablePersistentMode(false)
                .build()
            val res = CountDownLatch(1)
            var err = -1
            mgr.connect(ch, cfg, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { err = -1; res.countDown() }
                override fun onFailure(reason: Int) { err = reason; res.countDown() }
            })
            res.await(5, TimeUnit.SECONDS)
            if (err >= 0) throw IOException("p2p connect refused (${reason(err)})")
            L.i("p2p", "joining $name")
            if (!formed.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                cancel()
                throw IOException("radio group $name not found")
            }
        }
        lastJoinMs = SystemClock.elapsedRealtime() - t0
        val go = info?.groupOwnerAddress ?: InetAddress.getByName("192.168.49.1")
        val net = p2pNetwork()
        L.i("p2p", "group joined in $lastJoinMs ms, freq ${group?.frequency} MHz, connecting ${go.hostAddress} (network ${net ?: "unbound"})")
        // the radio's server may need a moment after the group came up
        var last: Exception? = null
        repeat(5) { n ->
            try { return SocketConn.open(go, GdWire.PORT, "Wi-Fi Direct", net) } catch (e: Exception) { last = e; Thread.sleep(400L * (n + 1)) }
        }
        throw IOException("radio not answering on ${go.hostAddress}: ${last?.message}")
    }

    val frequency get() = group?.frequency ?: 0

    private fun alreadyIn(name: String): Boolean {
        val g = group; val i = info
        return g != null && i?.groupFormed == true && !i.isGroupOwner && g.networkName == name
    }

    /** Android 17 may expose the group client as its own network; bind to it if so. */
    private fun p2pNetwork(): Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val lp = cm.getLinkProperties(n) ?: continue
            if (lp.interfaceName?.startsWith("p2p") == true) return n
        }
        return null
    }

    fun cancel() {
        val ch = channel ?: return
        mgr.cancelConnect(ch, null)
        mgr.removeGroup(ch, null)
    }

    fun close() {
        cancel()
        runCatching { ctx.unregisterReceiver(receiver) }
        handler.postDelayed({ thread.quitSafely() }, 500)
    }

    private fun reason(r: Int) = when (r) {
        WifiP2pManager.P2P_UNSUPPORTED -> "unsupported"
        WifiP2pManager.BUSY -> "busy"
        WifiP2pManager.ERROR -> "error"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "no service requests"
        else -> "code $r"
    }
}
