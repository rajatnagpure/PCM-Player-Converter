package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.LIST_CHUNK
import com.rajatnagpure.pcmplayerconverter.domain.model.wavOf
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmSamplesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val sound = ByteArray(1000) { (it * 31).toByte() }

    private fun file(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }
    private fun samplesOf(bytes: ByteArray) = PcmSamples(file(bytes)).open().use { it.readBytes() }

    @Test
    fun `a raw file is all samples`() {
        assertArrayEquals(sound, samplesOf(sound))
        assertEquals(0L, PcmSamples(file(ByteArray(0))).length)
    }

    @Test
    fun `a WAV is its sound only, without the header or the tags after it`() {
        assertArrayEquals(sound, samplesOf(wavOf(sound)))
        assertArrayEquals(sound, samplesOf(wavOf(sound, before = LIST_CHUNK, after = LIST_CHUNK)))
    }

    @Test
    fun `a WAV from a recorder that was cut off keeps all its sound`() {
        assertArrayEquals(sound, samplesOf(wavOf(sound, dataSize = 0)))
        assertArrayEquals(sound, samplesOf(wavOf(sound, dataSize = 0xFFFFFFFFL)))
    }

    @Test
    fun `turning a WAV into a WAV doesn't put its header into the sound`() {
        val config = AudioConfig(sampleRate = 16000, channels = 1)
        val output = PcmConverter().rawToWave(config, file(wavOf(sound, after = LIST_CHUNK)), folder.newFile())
        assertArrayEquals(wavOf(sound), output.readBytes())
    }
}
