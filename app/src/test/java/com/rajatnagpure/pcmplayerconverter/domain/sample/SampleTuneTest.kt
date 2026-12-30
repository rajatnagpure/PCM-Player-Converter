package com.rajatnagpure.pcmplayerconverter.domain.sample

import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileSniffer
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleTuneTest {

    private val bytes: ByteArray = SampleTune.samples()
    private val samples: ShortArray = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }

    @Test
    fun `is four seconds long with the settings it sets`() {
        val config = SampleTune.applyTo(AudioConfig(8000, 1, PcmEncoding.BIT_8, AudioOutputFormat.M4A))
        assertEquals(AudioConfig(44100, 2, PcmEncoding.BIT_16, AudioOutputFormat.M4A), config)
        assertEquals(4 * config.sampleRate * config.channels * config.encoding.bitDepth / 8, bytes.size)
    }

    @Test
    fun `is loud enough to hear, doesn't distort, and starts and ends without a click`() {
        val loudest = samples.maxOf { abs(it.toInt()) }
        assertTrue("$loudest", loudest in 20_000..30_000)
        assertTrue(abs(samples.first().toInt()) < 100)
        assertTrue(abs(samples.last().toInt()) < 100)
    }

    @Test
    fun `counts as raw PCM`() {
        assertEquals(FileKind.Raw, FileSniffer.identify(bytes.copyOf(FileSniffer.HEAD_BYTES), SampleTune.FILE_NAME))
    }
}
