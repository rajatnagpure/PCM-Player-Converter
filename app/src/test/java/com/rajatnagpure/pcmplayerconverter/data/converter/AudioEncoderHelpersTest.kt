package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.data.audio.PcmRecorder
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioEncoderHelpersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `toPcm16Le converts 8-bit unsigned PCM to signed 16-bit LE`() {
        val input = byteArrayOf(0, 128.toByte(), 255.toByte())
        val out = ByteArray(6)
        val written = AudioEncoder.toPcm16Le(input, input.size, PcmEncoding.BIT_8, out)
        assertEquals(6, written)
        val shorts = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals((-32768).toShort(), shorts.get(0))
        assertEquals(0.toShort(), shorts.get(1))
        assertEquals((127 shl 8).toShort(), shorts.get(2))
    }

    @Test
    fun `toPcm16Le converts 32-bit float LE PCM to signed 16-bit LE with clamping`() {
        val input = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(0f).putFloat(1.5f).putFloat(-1.0f).array()
        val out = ByteArray(6)
        val written = AudioEncoder.toPcm16Le(input, input.size, PcmEncoding.FLOAT_32, out)
        assertEquals(6, written)
        val shorts = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(0.toShort(), shorts.get(0))
        assertEquals(32767.toShort(), shorts.get(1))
        assertEquals((-32767).toShort(), shorts.get(2))
    }

    @Test
    fun `patchFlacTotalSamples writes 36-bit sample count without touching upper bits`() {
        val flac = tempFolder.newFile("test.flac")
        val header = ByteArray(42)
        "fLaC".toByteArray().copyInto(header, 0)
        header[21] = 0xF0.toByte() // upper 4 bits belong to bits-per-sample
        flac.writeBytes(header)

        val samples = 2_646_000L // 60 s at 44.1 kHz
        AudioEncoder.patchFlacTotalSamples(flac, samples)

        val updated = flac.readBytes()
        assertEquals(0xF0, updated[21].toInt() and 0xF0)
        val decoded = ((updated[21].toLong() and 0x0F) shl 32) or
            ((updated[22].toLong() and 0xFF) shl 24) or
            ((updated[23].toLong() and 0xFF) shl 16) or
            ((updated[24].toLong() and 0xFF) shl 8) or
            (updated[25].toLong() and 0xFF)
        assertEquals(samples, decoded)
    }

    @Test
    fun `peakAmplitude supports 8-bit, 16-bit, and 32-bit float PCM`() {
        assertEquals(0.5f, PcmRecorder.peakAmplitude(byteArrayOf(128.toByte(), 192.toByte()), 2, PcmEncoding.BIT_8), 0.01f)
        val pcm16 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(-16384).array()
        assertEquals(0.5f, PcmRecorder.peakAmplitude(pcm16, 4, PcmEncoding.BIT_16), 0.01f)
        val pcmFloat = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f).putFloat(-0.75f).array()
        assertEquals(0.75f, PcmRecorder.peakAmplitude(pcmFloat, 8, PcmEncoding.FLOAT_32), 0.01f)
    }
}
