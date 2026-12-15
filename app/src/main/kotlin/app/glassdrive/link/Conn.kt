package app.glassdrive.link

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import app.glassdrive.core.wire.GdWire
import app.glassdrive.util.L
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** One open byte stream to the radio, whatever carries it. */
interface Conn {
    val input: InputStream
    val output: OutputStream
    /** Short name for status and diagnostics: "Wi-Fi Direct", "WLAN", "USB". */
    val kind: String
    val detail: String
    fun close()
}

class SocketConn(private val s: Socket, override val kind: String) : Conn {
    override val input: InputStream = BufferedInputStream(s.getInputStream(), 64 * 1024)
    override val output: OutputStream = s.getOutputStream()
    override val detail = "${s.inetAddress.hostAddress}:${s.port}"
    override fun close() { runCatching { s.close() } }

    companion object {
        /** TCP for low latency: no Nagle, generous buffers, fast dead-link detection via our pings. */
        /**
         * Under a VPN that may not be bypassed (Paul's phone: Tailscale) Android refuses to bind a
         * socket to the Wi-Fi network (EPERM). Then the normal routing is used: a VPN without exit
         * node only takes its own addresses, so the radio's subnet still goes over Wi-Fi.
         */
        @Volatile var bindingRefused = false; private set

        fun open(addr: InetAddress, port: Int, kind: String, network: Network?, timeoutMs: Int = 3_000): SocketConn {
            if (network != null && !bindingRefused) {
                try {
                    return openOn(addr, port, kind, network, timeoutMs)
                } catch (e: java.net.SocketException) {
                    if (e.message?.contains("EPERM") != true) throw e
                    bindingRefused = true
                    L.w("link", "binding to the network refused (VPN?), using normal routing")
                }
            }
            return openOn(addr, port, kind, null, timeoutMs)
        }

        private fun openOn(addr: InetAddress, port: Int, kind: String, network: Network?, timeoutMs: Int): SocketConn {
            val s = network?.socketFactory?.createSocket() ?: Socket()
            s.tcpNoDelay = true
            s.sendBufferSize = 512 * 1024
            s.receiveBufferSize = 256 * 1024
            s.trafficClass = 0xB8   // DSCP EF: Wi-Fi WMM voice/video queue
            s.connect(InetSocketAddress(addr, port), timeoutMs)
            s.soTimeout = 5_000     // pings come every second; 5 s of silence = link dead
            return SocketConn(s, kind)
        }
    }
}

/** USB accessory (AOA): the radio is the USB host, we are the accessory. */
class AccessoryConn(private val pfd: ParcelFileDescriptor, acc: UsbAccessory) : Conn {
    // AOA bulk reads must be at least one USB transfer large, otherwise data is lost: read through a big buffer
    override val input: InputStream = BufferedInputStream(FileInputStream(pfd.fileDescriptor), 64 * 1024)
    override val output: OutputStream = FileOutputStream(pfd.fileDescriptor)
    override val kind = "USB"
    override val detail = "${acc.manufacturer} ${acc.model}"
    override fun close() { runCatching { pfd.close() } }

    companion object {
        fun find(ctx: Context): UsbAccessory? {
            val um = ctx.getSystemService(UsbManager::class.java) ?: return null
            return um.accessoryList?.firstOrNull { it.manufacturer == AOA_MANUFACTURER && it.model == AOA_MODEL }
        }

        fun open(ctx: Context, acc: UsbAccessory): AccessoryConn {
            val um = ctx.getSystemService(UsbManager::class.java)
            if (!um.hasPermission(acc)) throw IOException("no permission for USB accessory")
            val pfd = um.openAccessory(acc) ?: throw IOException("openAccessory failed")
            return AccessoryConn(pfd, acc)
        }

        const val AOA_MANUFACTURER = "NeoKit"
        const val AOA_MODEL = "GlassDrive Radio"
    }
}

object Lan {
    /**
     * TCP to the radio in a WLAN (radio hotspot, same WLAN) or 127.0.0.1 (adb tunnel for tests).
     * The socket is bound to the Wi-Fi network that holds the radio's subnet: a WLAN without
     * internet is not the default network, unbound traffic would go to mobile data.
     */
    fun open(ctx: Context, host: String, port: Int = GdWire.PORT): SocketConn {
        val addr = InetAddress.getByName(host)
        val net = if (addr.isLoopbackAddress) null else wifiFor(ctx, addr)
        L.i("link", "lan connect ${addr.hostAddress}:$port via ${if (net == null) "default" else "wifi $net"}")
        return SocketConn.open(addr, port, if (addr.isLoopbackAddress) "adb" else "WLAN", net)
    }

    fun wifiFor(ctx: Context, addr: InetAddress): Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val nets = cm.allNetworks
        for (n in nets) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            if (lp.linkAddresses.any { la -> la.address is Inet4Address && addr is Inet4Address && sameSubnet(la.address, addr, la.prefixLength) }) return n
        }
        return null
    }

    private fun sameSubnet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
        val x = a.address; val y = b.address
        var bits = prefix
        for (i in x.indices) {
            if (bits <= 0) return true
            val mask = if (bits >= 8) 0xff else (0xff shl (8 - bits)) and 0xff
            if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }
}
