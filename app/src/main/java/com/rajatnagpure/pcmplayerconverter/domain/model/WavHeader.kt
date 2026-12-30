package com.rajatnagpure.pcmplayerconverter.domain.model

import java.io.InputStream

/** The part of a WAV file that says how its samples were recorded, and where in the file they are. */
data class WavHeader(
    val format: Int,
    val channels: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    /** Where the samples start, counted from the beginning of the file. */
    val dataOffset: Long,
    /** How many bytes of samples the header promises. Recorders that were cut off leave 0 or 0xFFFFFFFF here. */
    val dataSize: Long
) {

    /** True if the samples are plain PCM, so taking the header off is all it takes. False for compressed WAVs. */
    val isPlainPcm: Boolean get() = format == FORMAT_PCM || format == FORMAT_FLOAT

    /** [config] with this file's own settings, or null if they're ones this app can't play: 24-bit, compressed, surround. */
    fun applyTo(config: AudioConfig): AudioConfig? {
        val encoding = when {
            format == FORMAT_PCM && bitsPerSample == 8 -> PcmEncoding.BIT_8
            format == FORMAT_PCM && bitsPerSample == 16 -> PcmEncoding.BIT_16
            format == FORMAT_FLOAT && bitsPerSample == 32 -> PcmEncoding.FLOAT_32
            else -> return null
        }
        if (channels !in 1..2 || sampleRate !in 1..MAX_SAMPLE_RATE) return null
        return config.copy(sampleRate = sampleRate, channels = channels, encoding = encoding)
    }

    companion object {
        private const val FORMAT_PCM = 1
        private const val FORMAT_FLOAT = 3
        private const val FORMAT_EXTENSIBLE = 0xFFFE
        private const val MAX_SAMPLE_RATE = 384_000

        /** Reads the header at the start of [input]. Null if it isn't a WAV file, or if the header is incomplete. */
        fun read(input: InputStream): WavHeader? {
            val start = input.take(12) ?: return null
            if (start.text(0) !in setOf("RIFF", "RF64") || start.text(8) != "WAVE") return null
            var at = 12L
            var fmt: ByteArray? = null
            while (true) {
                val chunk = input.take(8) ?: return null
                val size = chunk.uint32(4)
                val space = size + size % 2 // chunks start at even places, so an odd one is followed by an empty byte
                var left = space
                at += 8
                when (chunk.text(0)) {
                    "data" -> return fmt?.let { from(it, dataOffset = at, dataSize = size) }
                    "fmt " -> {
                        fmt = input.take(size.coerceAtMost(40).toInt()) ?: return null
                        left -= fmt.size
                    }
                }
                if (!input.skipFully(left)) return null
                at += space
            }
        }

        private fun from(fmt: ByteArray, dataOffset: Long, dataSize: Long): WavHeader? {
            if (fmt.size < 16) return null
            // "Extensible" WAVs keep the real format in the first two bytes of a longer id
            val format = fmt.uint16(0).let { if (it == FORMAT_EXTENSIBLE && fmt.size >= 26) fmt.uint16(24) else it }
            return WavHeader(
                format = format,
                channels = fmt.uint16(2),
                sampleRate = fmt.uint32(4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                bitsPerSample = fmt.uint16(14),
                dataOffset = dataOffset,
                dataSize = dataSize
            )
        }

        private fun InputStream.take(count: Int): ByteArray? {
            val bytes = ByteArray(count)
            var filled = 0
            while (filled < count) {
                val read = read(bytes, filled, count - filled)
                if (read < 0) return null
                filled += read
            }
            return bytes
        }

        private fun InputStream.skipFully(count: Long): Boolean {
            var left = count
            while (left > 0) {
                val skipped = skip(left)
                // skip() may do nothing without being at the end; only read() can tell
                if (skipped > 0) left -= skipped else if (read() < 0) return false else left--
            }
            return true
        }

        private fun ByteArray.text(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)
        private fun ByteArray.uint16(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
        private fun ByteArray.uint32(at: Int) = uint16(at).toLong() or (uint16(at + 2).toLong() shl 16)
    }
}
