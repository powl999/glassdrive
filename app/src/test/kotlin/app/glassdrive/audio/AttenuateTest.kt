package app.glassdrive.audio

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** CarAudio.attenuate scales 16-bit LE PCM to 3/4 without sign-extension bugs or clipping. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AttenuateTest {
    private fun pcm(vararg samples: Int): ByteArray {
        val b = ByteArray(samples.size * 2)
        samples.forEachIndexed { i, s -> b[i * 2] = s.toByte(); b[i * 2 + 1] = (s shr 8).toByte() }
        return b
    }

    private fun samplesOf(b: ByteArray): List<Int> =
        (0 until b.size / 2).map { ((b[it * 2].toInt() and 0xff) or ((b[it * 2 + 1].toInt() and 0xff) shl 8)).toShort().toInt() }

    @Test fun scalesPositive() {
        val b = pcm(1000)
        CarAudio.attenuate(b, b.size)
        assertEquals(750, samplesOf(b)[0])
    }

    @Test fun scalesNegativeWithoutSignExtensionBug() {
        val b = pcm(-1000)
        CarAudio.attenuate(b, b.size)
        assertEquals(-750, samplesOf(b)[0])   // was prone to a sign-extension error on the high byte
    }

    @Test fun extremesDoNotClipWrong() {
        val b = pcm(Short.MAX_VALUE.toInt(), Short.MIN_VALUE.toInt())
        CarAudio.attenuate(b, b.size)
        val out = samplesOf(b)
        assertEquals(24575, out[0])   // 32767 * 3 / 4
        assertEquals(-24576, out[1])  // -32768 * 3 / 4
    }

    @Test fun oddTrailingByteUntouched() {
        val b = pcm(2000) + byteArrayOf(0x7f)  // dangling byte must be left alone
        CarAudio.attenuate(b, b.size)
        assertEquals(1500, samplesOf(b.copyOf(2))[0])
        assertEquals(0x7f.toByte(), b[2])
    }
}
