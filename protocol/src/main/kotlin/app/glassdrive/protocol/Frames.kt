package app.glassdrive.protocol

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * AAP transport frames: u8 channel, u8 flags, u16 length, [u32 total length if first of
 * several], payload. A message may span several frames; encrypted frames carry TLS records.
 */
object Frames {
    const val FIRST = 0x01
    const val LAST = 0x02
    const val CONTROL = 0x04   // control message on a non-control channel
    const val ENCRYPTED = 0x08
    const val MAX_PAYLOAD = 0x4000

    class Frame(val channel: Int, val flags: Int, val payload: ByteArray) {
        val first get() = flags and FIRST != 0
        val last get() = flags and LAST != 0
        val encrypted get() = flags and ENCRYPTED != 0
    }

    class Io(input: InputStream, output: OutputStream) {
        private val inp = DataInputStream(input)
        private val out = DataOutputStream(output.buffered())

        fun read(): Frame {
            val channel = inp.readUnsignedByte()
            val flags = inp.readUnsignedByte()
            val len = inp.readUnsignedShort()
            if (flags and FIRST != 0 && flags and LAST == 0) inp.readInt() // total size, not needed
            val payload = ByteArray(len).also { inp.readFully(it) }
            return Frame(channel, flags, payload)
        }

        @Synchronized
        fun write(channel: Int, flags: Int, payload: ByteArray, totalSize: Int = payload.size) {
            out.writeByte(channel)
            out.writeByte(flags)
            out.writeShort(payload.size)
            if (flags and FIRST != 0 && flags and LAST == 0) out.writeInt(totalSize)
            out.write(payload)
            out.flush()
        }
    }
}
