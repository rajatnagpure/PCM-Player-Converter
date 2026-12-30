package com.rajatnagpure.pcmplayerconverter.data.converter

import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * The samples in a file: all of a raw one, but only the sound in a WAV. Its header, and the tags some programs
 * write after the sound, would be heard as clicks.
 */
class PcmSamples(private val file: File) {

    /** Where the samples start in the file. */
    val offset: Long

    /** How many bytes of samples there are. */
    val length: Long

    init {
        val header = headerOf(file)
        offset = header?.dataOffset ?: 0L
        val rest = file.length() - offset
        length = header?.dataSize?.takeIf { it in 1..rest } ?: rest
    }

    fun open(): InputStream {
        val input = FileInputStream(file)
        input.channel.position(offset)
        return Limited(input, length)
    }

    private class Limited(private val input: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else input.read().also { if (it >= 0) left-- }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (left <= 0) return -1
            return input.read(buffer, offset, minOf(length.toLong(), left).toInt()).also { if (it > 0) left -= it }
        }

        override fun close() = input.close()
    }

    companion object {
        fun headerOf(file: File): WavHeader? = FileInputStream(file).buffered().use(WavHeader::read)
    }
}
