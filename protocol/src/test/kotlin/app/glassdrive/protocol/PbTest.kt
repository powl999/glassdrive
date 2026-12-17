package app.glassdrive.protocol

import app.glassdrive.protocol.Pb.str
import app.glassdrive.protocol.Pb.uint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The tiny protobuf writer/reader that the AAP handshake relies on. */
class PbTest {
    @Test fun roundTripsScalarsAndStrings() {
        val bytes = Pb.Writer()
            .uint(1, 300)            // multi-byte varint
            .bool(2, true)
            .str(3, "hü")            // multi-byte UTF-8
            .toByteArray()
        val f = Pb.parse(bytes)
        assertEquals(300L, f.uint(1))
        assertEquals(1L, f.uint(2))
        assertEquals("hü", f.str(3))
    }

    @Test fun roundTripsNestedMessage() {
        val inner = Pb.Writer().uint(1, 1280).uint(2, 720)
        val f = Pb.parse(Pb.Writer().msg(5, inner).toByteArray())
        val nested = f.first { it.number == 5 }.bytes!!
        val g = Pb.parse(nested)
        assertEquals(1280L, g.uint(1))
        assertEquals(720L, g.uint(2))
    }

    @Test fun varintBoundaries() {
        listOf(0L, 1L, 127L, 128L, 16_383L, 16_384L, Int.MAX_VALUE.toLong(), Long.MAX_VALUE).forEach { v ->
            val f = Pb.parse(Pb.Writer().uint(1, v).toByteArray())
            assertEquals(v, f.uint(1), "round-trip $v")
        }
    }

    @Test fun missingFieldIsNull() {
        val f = Pb.parse(Pb.Writer().uint(1, 5).toByteArray())
        assertNull(f.uint(99))
        assertNull(f.str(99))
    }

    @Test fun truncatedVarintThrows() {
        assertFailsWith<IllegalArgumentException> { Pb.parse(byteArrayOf(0x08, 0x80.toByte())) } // key then continuation with no end
    }

    @Test fun badLengthDelimitedThrows() {
        // field 3, wire type 2 (len-delimited), claims 10 bytes but none follow
        assertFailsWith<IllegalArgumentException> { Pb.parse(byteArrayOf(0x1a, 0x0a)) }
    }

    @Test fun unknownWireTypeThrows() {
        assertFailsWith<IllegalArgumentException> { Pb.parse(byteArrayOf((3 shl 3 or 3).toByte())) } // wire type 3
    }

    @Test fun dumpNeverThrowsOnGarbage() {
        // dump must stay best-effort on malformed input
        val out = Pb.dump(byteArrayOf(0x1a, 0x0a, 0x00))
        assertTrue(out.isNotEmpty())
    }
}
