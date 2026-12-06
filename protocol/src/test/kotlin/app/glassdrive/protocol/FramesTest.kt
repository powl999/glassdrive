package app.glassdrive.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AAP transport framing: header layout and the optional u32 total-length on a first-of-many frame. */
class FramesTest {
    private fun roundTrip(channel: Int, flags: Int, payload: ByteArray, total: Int = payload.size): Frames.Frame {
        val bos = ByteArrayOutputStream()
        Frames.Io(ByteArrayInputStream(ByteArray(0)), bos).write(channel, flags, payload, total)
        return Frames.Io(ByteArrayInputStream(bos.toByteArray()), ByteArrayOutputStream()).read()
    }

    @Test fun singleCompleteFrame() {
        val f = roundTrip(3, Frames.FIRST or Frames.LAST, byteArrayOf(1, 2, 3))
        assertEquals(3, f.channel)
        assertTrue(f.first && f.last)
        assertContentEquals(byteArrayOf(1, 2, 3), f.payload)
    }

    @Test fun firstOfManyCarriesTotalLength() {
        // a FIRST-without-LAST frame writes the u32 total; read must consume it and still return the payload
        val f = roundTrip(1, Frames.FIRST, byteArrayOf(9, 9), total = 5000)
        assertTrue(f.first && !f.last)
        assertContentEquals(byteArrayOf(9, 9), f.payload)
    }

    @Test fun headerByteLayout() {
        val bos = ByteArrayOutputStream()
        Frames.Io(ByteArrayInputStream(ByteArray(0)), bos).write(7, Frames.LAST, byteArrayOf(0x42))
        val raw = bos.toByteArray()
        assertEquals(7, raw[0].toInt() and 0xff)                      // channel
        assertEquals(Frames.LAST, raw[1].toInt() and 0xff)           // flags
        assertEquals(1, ((raw[2].toInt() and 0xff) shl 8) or (raw[3].toInt() and 0xff)) // u16 length
        assertEquals(0x42, raw[4].toInt() and 0xff)                  // payload, no u32 total for LAST
    }

    @Test fun flagAccessors() {
        val f = roundTrip(0, Frames.FIRST or Frames.LAST or Frames.ENCRYPTED, byteArrayOf(0))
        assertTrue(f.encrypted && f.first && f.last)
    }
}
