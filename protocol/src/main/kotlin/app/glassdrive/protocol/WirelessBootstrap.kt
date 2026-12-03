package app.glassdrive.protocol

import app.glassdrive.protocol.Pb.str
import app.glassdrive.protocol.Pb.uint
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Wireless Android Auto bootstrap over Bluetooth RFCOMM (phone side).
 * The head unit connects to the phone's RFCOMM service [SERVICE_UUID] and tells it which
 * Wi-Fi to join and where to open the TCP connection. Frame: u16 length, u16 id, protobuf.
 */
object WirelessBootstrap {
    const val SERVICE_UUID = "4de17a00-52cb-11e6-bdf4-0800200c9a66"

    const val START_REQUEST = 1     // HU -> phone: ip, port
    const val INFO_REQUEST = 2      // phone -> HU
    const val INFO_RESPONSE = 3     // HU -> phone: ssid, key, bssid, security, ap type
    const val VERSION_REQUEST = 4
    const val VERSION_RESPONSE = 5
    const val CONNECT_STATUS = 6    // phone -> HU
    const val START_RESPONSE = 7    // phone -> HU
    const val PING_REQUEST = 8
    const val PING_RESPONSE = 9

    class Message(val id: Int, val payload: ByteArray)

    data class Target(val ip: String, val port: Int)
    data class WifiInfo(val ssid: String, val key: String, val bssid: String?, val securityMode: Long, val apType: Long)

    class Channel(input: InputStream, output: OutputStream) {
        private val inp = DataInputStream(input)
        private val out = DataOutputStream(output)

        fun read(): Message {
            val len = inp.readUnsignedShort()
            val id = inp.readUnsignedShort()
            val payload = ByteArray(len).also { inp.readFully(it) }
            return Message(id, payload)
        }

        fun write(id: Int, payload: ByteArray = ByteArray(0)) {
            out.writeShort(payload.size)
            out.writeShort(id)
            out.write(payload)
            out.flush()
        }
    }

    fun parseStart(p: ByteArray): Target {
        val f = Pb.parse(p)
        return Target(f.str(1) ?: error("no ip"), (f.uint(2) ?: 5288L).toInt())
    }

    fun parseInfo(p: ByteArray): WifiInfo {
        val f = Pb.parse(p)
        return WifiInfo(f.str(1) ?: error("no ssid"), f.str(2) ?: "", f.str(3), f.uint(4) ?: 0, f.uint(5) ?: 0)
    }

    fun startResponse(t: Target) = Pb.Writer().str(1, t.ip).uint(2, t.port.toLong()).uint(3, 0).toByteArray()
    /** Answer to the HU's version request: major 1, minor 0, device serial, status 0 (success). */
    fun versionResponse(serial: String = "GlassDrive") =
        Pb.Writer().uint(1, 1).uint(2, 0).str(3, serial).uint(4, 0).toByteArray()

    fun connectStatus() = Pb.Writer().uint(1, 0).toByteArray()
}
