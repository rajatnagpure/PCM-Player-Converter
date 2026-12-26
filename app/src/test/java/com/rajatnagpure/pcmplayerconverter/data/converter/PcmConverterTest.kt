package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.data.local.COPY_BUFFER_BYTES
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmConverterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val converter = PcmConverter()

    @Test
    fun `rawToWave generates correct wav header and file content`() {
        // Arrange
        val rawFile = tempFolder.newFile("test.pcm")
        val content = ByteArray(100) { it.toByte() }
        rawFile.writeBytes(content)
        
        val wavFile = tempFolder.newFile("test.wav")
        val config = AudioConfig(sampleRate = 44100, channels = 2, encoding = PcmEncoding.BIT_16)

        // Act
        val result = converter.rawToWave(config, rawFile, wavFile)

        // Assert
        assertTrue(result.exists())
        assertTrue(result.length() > content.size) // Header + content
        
        val wavBytes = result.readBytes()
        // Header is 44 bytes
        assertEquals(44 + content.size, wavBytes.size)
        
        // Check RIFF header
        assertEquals('R'.code.toByte(), wavBytes[0])
        assertEquals('I'.code.toByte(), wavBytes[1])
        assertEquals('F'.code.toByte(), wavBytes[2])
        assertEquals('F'.code.toByte(), wavBytes[3])
        
        // Check WAVE fmt
        assertEquals('W'.code.toByte(), wavBytes[8])
        assertEquals('A'.code.toByte(), wavBytes[9])
        assertEquals('V'.code.toByte(), wavBytes[10])
        assertEquals('E'.code.toByte(), wavBytes[11])
    }

    @Test
    fun `rawToWave writes the exact header and leaves the samples untouched`() {
        val rawFile = tempFolder.newFile("mono.pcm")
        // Longer than one copy buffer, and not a whole number of buffers
        val content = ByteArray(COPY_BUFFER_BYTES + 12_345) { (it * 31).toByte() }
        rawFile.writeBytes(content)
        val config = AudioConfig(sampleRate = 48000, channels = 1, encoding = PcmEncoding.FLOAT_32)

        val wav = converter.rawToWave(config, rawFile, tempFolder.newFile("mono.wav")).readBytes()

        fun int(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun short(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        val header = "RIFF".toByteArray() + int(36 + content.size) + "WAVEfmt ".toByteArray() + int(16) +
            short(3) + short(1) + int(48000) + int(48000 * 4) + short(4) + short(32) + "data".toByteArray() + int(content.size)
        assertArrayEquals(header, wav.copyOfRange(0, 44))
        assertArrayEquals(content, wav.copyOfRange(44, wav.size))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rawToWave rejects non-positive sample rate`() {
        val rawFile = tempFolder.newFile("bad_rate.pcm").apply { writeBytes(ByteArray(16)) }
        converter.rawToWave(AudioConfig(sampleRate = 0), rawFile, tempFolder.newFile("out.wav"))
    }

    @Test
    fun `rawToWave stream writes identical bytes and returns total length`() {
        val rawFile = tempFolder.newFile("stream.pcm")
        val content = ByteArray(1024) { (it * 17).toByte() }
        rawFile.writeBytes(content)
        val config = AudioConfig(sampleRate = 44100, channels = 2, encoding = PcmEncoding.BIT_16)

        val expected = converter.rawToWave(config, rawFile, tempFolder.newFile("expected.wav")).readBytes()
        val out = java.io.ByteArrayOutputStream()
        val written = converter.rawToWaveStream(config, rawFile, out)

        assertEquals(expected.size.toLong(), written)
        assertArrayEquals(expected, out.toByteArray())
    }
}
