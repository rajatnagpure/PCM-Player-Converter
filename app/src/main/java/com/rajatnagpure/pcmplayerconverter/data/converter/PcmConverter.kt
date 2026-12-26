package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.data.local.COPY_BUFFER_BYTES
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PcmConverter @Inject constructor() {

    /**
     * Writes a WAV header followed by the PCM bytes unchanged. The samples are expected to be little
     * endian already, which is what Android's AudioRecord produces and what WAV needs.
     * The file is copied piece by piece, so a long recording never has to fit in memory.
     */
    fun rawToWave(config: AudioConfig, rawFile: File, waveFile: File): File {
        FileInputStream(rawFile).use { input ->
            FileOutputStream(waveFile).use { output ->
                output.write(waveHeader(config, dataSize = input.channel.size().toInt()))
                input.copyTo(output, COPY_BUFFER_BYTES)
            }
        }
        return waveFile
    }

    // see http://ccrma.stanford.edu/courses/422/projects/WaveFormat/
    private fun waveHeader(config: AudioConfig, dataSize: Int): ByteArray {
        val bitsPerSample = config.encoding.bitDepth
        return ByteBuffer.allocate(WAVE_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII)) // chunk id
            .putInt(36 + dataSize) // chunk size
            .put("WAVE".toByteArray(Charsets.US_ASCII)) // format
            .put("fmt ".toByteArray(Charsets.US_ASCII)) // subchunk 1 id
            .putInt(16) // subchunk 1 size
            .putShort(1.toShort()) // audio format (1 = PCM)
            .putShort(config.channels.toShort()) // number of channels
            .putInt(config.sampleRate) // sample rate
            .putInt(config.sampleRate * config.channels * bitsPerSample / 8) // byte rate
            .putShort((config.channels * bitsPerSample / 8).toShort()) // block align
            .putShort(bitsPerSample.toShort()) // bits per sample
            .put("data".toByteArray(Charsets.US_ASCII)) // subchunk 2 id
            .putInt(dataSize) // subchunk 2 size
            .array()
    }

    private companion object {
        const val WAVE_HEADER_BYTES = 44
    }
}
