package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.data.local.COPY_BUFFER_BYTES
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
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
        FileOutputStream(waveFile).use { output ->
            rawToWaveStream(config, rawFile, output)
        }
        return waveFile
    }

    /** Streams a WAV header and raw PCM bytes directly to [output], avoiding a temp file copy. */
    fun rawToWaveStream(config: AudioConfig, rawFile: File, output: OutputStream): Long {
        require(config.sampleRate > 0) { "Sample rate must be positive" }
        FileInputStream(rawFile).use { input ->
            val dataSize = input.channel.size()
            require(dataSize <= MAX_WAV_DATA_BYTES) { "PCM file exceeds 2 GB WAV limit" }
            output.write(waveHeader(config, dataSize = dataSize.toInt()))
            val copied = input.copyTo(output, COPY_BUFFER_BYTES)
            return WAVE_HEADER_BYTES + copied
        }
    }

    // see http://ccrma.stanford.edu/courses/422/projects/WaveFormat/
    private fun waveHeader(config: AudioConfig, dataSize: Int): ByteArray {
        val bitsPerSample = config.encoding.bitDepth
        val audioFormat: Short = if (config.encoding == com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding.FLOAT_32) {
            WAVE_FORMAT_IEEE_FLOAT
        } else {
            WAVE_FORMAT_PCM
        }
        return ByteBuffer.allocate(WAVE_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII)) // chunk id
            .putInt(36 + dataSize) // chunk size
            .put("WAVE".toByteArray(Charsets.US_ASCII)) // format
            .put("fmt ".toByteArray(Charsets.US_ASCII)) // subchunk 1 id
            .putInt(16) // subchunk 1 size
            .putShort(audioFormat) // 1 = PCM, 3 = IEEE float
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
        const val WAVE_FORMAT_PCM: Short = 1
        const val WAVE_FORMAT_IEEE_FLOAT: Short = 3
        const val MAX_WAV_DATA_BYTES = Int.MAX_VALUE - 36L
    }
}
