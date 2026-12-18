package app.glassdrive.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.glassdrive.util.L

/**
 * 19.12.: Tailscale on Paul's phone lets no app past the VPN, so binding the socket to the dongle's
 * Wi-Fi fails with EPERM and the car never connected. The dongle has no internet anyway: while the
 * car is connected Tailscale is paused through its own intent (com.tailscale.ipn.DISCONNECT_VPN,
 * meant for automation apps) and switched back on [RESUME_AFTER_MS] after the last session.
 */
object VpnPause {
    private const val TAILSCALE = "com.tailscale.ipn"
    private const val RESUME_AFTER_MS = 120_000L

    @Volatile private var paused = false
    @Volatile private var resumeAt = 0L

    fun vpnActive(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    /** Before connecting to the dongle: no VPN, or it is paused now. False when a VPN stays in the way. */
    fun clear(ctx: Context): Boolean {
        if (!vpnActive(ctx)) return true
        if (!installed(ctx)) { L.w("dongle", "a VPN blocks the dongle's Wi-Fi: exclude GlassDrive in the VPN app"); return false }
        L.i("dongle", "Tailscale blocks the dongle's Wi-Fi: pausing it while the car is connected")
        send(ctx, "DISCONNECT_VPN")
        paused = true
        for (i in 0 until 60) { if (!vpnActive(ctx)) return true; Thread.sleep(100) }
        L.w("dongle", "Tailscale still on after 6 s")
        return !vpnActive(ctx)
    }

    /** The car is connected: a pending switch-back is off (only a real session cancels it, not attempts). */
    fun connected() { resumeAt = 0 }

    /** A session ended: switch Tailscale back on unless the car comes back within [RESUME_AFTER_MS]. */
    fun sessionEnded(ctx: Context) {
        // the first end counts: failed attempts afterwards (dongle on, no radio) must not push it back
        if (!paused || resumeAt != 0L) return
        val at = System.currentTimeMillis() + RESUME_AFTER_MS
        resumeAt = at
        val app = ctx.applicationContext
        Thread({
            Thread.sleep(RESUME_AFTER_MS)
            if (paused && resumeAt == at) { paused = false; resumeAt = 0; send(app, "CONNECT_VPN"); L.i("dongle", "car gone: Tailscale back on") }
        }, "vpn-resume").apply { isDaemon = true }.start()
    }

    private fun installed(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(TAILSCALE, 0) }.isSuccess

    private fun send(ctx: Context, action: String) {
        ctx.sendBroadcast(Intent("$TAILSCALE.$action").setComponent(ComponentName(TAILSCALE, "$TAILSCALE.IPNReceiver")))
    }
}
