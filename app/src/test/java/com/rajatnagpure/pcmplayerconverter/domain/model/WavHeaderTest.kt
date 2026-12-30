package com.rajatnagpure.pcmplayerconverter.domain.model

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Builds a WAV file. [before] and [after] are extra chunks around the sound, as many programs write them. */
internal fun wavOf(
    data: ByteArray, format: Int = 1, channels: Int = 1, sampleRate: Int = 16000, bits: Int = 16,
    dataSize: Long = data.size.toLong(), before: ByteArray = ByteArray(0), after: ByteArray = ByteArray(0), subFormat: Int? = null
): ByteArray = ByteArrayOutputStream().apply {
    fun number(value: Long, bytes: Int) = repeat(bytes) { write((value shr (8 * it)).toInt()) }
    write("RIFF".toByteArray()); number(36L + data.size, 4); write("WAVE".toByteArray())
    write(before)
    write("fmt ".toByteArray()); number(if (subFormat == null) 16 else 40, 4)
    number(format.toLong(), 2); number(channels.toLong(), 2); number(sampleRate.toLong(), 4)
    number(sampleRate.toLong() * channels * bits / 8, 4); number(channels * bits / 8L, 2); number(bits.toLong(), 2)
    if (subFormat != null) { number(22, 2); number(bits.toLong(), 2); number(3, 4); number(subFormat.toLong(), 2); write(ByteArray(14)) }
    write("data".toByteArray()); number(dataSize, 4); write(data); write(after)
}.toByteArray()

/** A chunk with an odd length, so it's followed by a byte of padding. */
internal val LIST_CHUNK = "LIST".toByteArray() + byteArrayOf(5, 0, 0, 0) + "title".toByteArray() + 0

class WavHeaderTest {

    private fun read(bytes: ByteArray) = WavHeader.read(bytes.inputStream())

    @Test
    fun `reads the settings and finds the samples`() {
        val header = read(wavOf(ByteArray(100), sampleRate = 48000, channels = 2))
        assertEquals(WavHeader(format = 1, channels = 2, sampleRate = 48000, bitsPerSample = 16, dataOffset = 44, dataSize = 100), header)
        assertEquals(AudioConfig(48000, 2, PcmEncoding.BIT_16, AudioOutputFormat.FLAC), header!!.applyTo(AudioConfig(outputFormat = AudioOutputFormat.FLAC)))
    }

    @Test
    fun `finds the samples behind other chunks`() {
        assertEquals(44L + LIST_CHUNK.size, read(wavOf(ByteArray(10), before = LIST_CHUNK))!!.dataOffset)
    }

    @Test
    fun `knows every kind that the app can play`() {
        assertEquals(PcmEncoding.BIT_8, read(wavOf(ByteArray(4), bits = 8))!!.applyTo(AudioConfig())!!.encoding)
        assertEquals(PcmEncoding.FLOAT_32, read(wavOf(ByteArray(4), format = 3, bits = 32))!!.applyTo(AudioConfig())!!.encoding)
        // "Extensible" files keep the real format further on
        assertEquals(PcmEncoding.BIT_16, read(wavOf(ByteArray(4), format = 0xFFFE, subFormat = 1))!!.applyTo(AudioConfig())!!.encoding)
    }

    @Test
    fun `says no to kinds that the app can't play`() {
        assertNull("24-bit", read(wavOf(ByteArray(6), bits = 24))!!.applyTo(AudioConfig()))
        assertNull("surround", read(wavOf(ByteArray(12), channels = 6))!!.applyTo(AudioConfig()))
        assertNull("no sample rate", read(wavOf(ByteArray(4), sampleRate = 0))!!.applyTo(AudioConfig()))
        val phoneCall = read(wavOf(ByteArray(4), format = 7, bits = 8))!!
        assertNull("compressed", phoneCall.applyTo(AudioConfig()))
        assertEquals(false, phoneCall.isPlainPcm)
    }

    @Test
    fun `anything else isn't a WAV header`() {
        assertNull(read(ByteArray(0)))
        assertNull(read("RIFF".toByteArray()))
        assertNull(read(ByteArray(200)))
        assertNull("cut off before the sound", read(wavOf(ByteArray(0)).copyOf(30)))
        assertTrue("a chunk that promises 4 GB doesn't hang", read(wavOf(ByteArray(4), before = "junk".toByteArray() + ByteArray(4) { -1 })) == null)
    }
}
