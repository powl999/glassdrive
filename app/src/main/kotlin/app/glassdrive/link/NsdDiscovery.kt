package app.glassdrive.link

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import app.glassdrive.util.L
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Finds the radio on the local network with DNS-SD, so the phone does not need its IP by hand.
 * NeoKit's GdService registers `_glassdrive._tcp` (see autokit-neu .../glassdrive/GdService.kt);
 * this is the matching discovery. Best-effort: no radio in time just means "not found on this
 * network", and the other transports (USB, a configured WLAN host, Wi-Fi Direct) still get their
 * chance in [app.glassdrive.link.StreamService.openConnBoth].
 */
object NsdDiscovery {
    /** Must match the serviceType NeoKit registers. */
    const val SERVICE_TYPE = "_glassdrive._tcp"

    /** Discover the radio and resolve its address; null if none answers within [timeoutMs]. */
    fun find(ctx: Context, timeoutMs: Long = 8_000): Pair<InetAddress, Int>? {
        val nm = ctx.getSystemService(NsdManager::class.java) ?: return null
        val latch = CountDownLatch(1)
        var found: Pair<InetAddress, Int>? = null
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (found != null) return
                nm.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        // latch.await() below has a happens-before edge with this countDown.
                        found = info.host to info.port
                        latch.countDown()
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                L.w("link", "nsd start failed ($errorCode)")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        if (!runCatching { nm.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener); true }.getOrDefault(false)) return null
        val answered = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        runCatching { nm.stopServiceDiscovery(listener) }
        val result = if (answered) found else null
        L.i("link", if (result != null) "nsd found ${result.first.hostAddress}:${result.second}" else "nsd: no radio within ${timeoutMs} ms")
        return result
    }
}