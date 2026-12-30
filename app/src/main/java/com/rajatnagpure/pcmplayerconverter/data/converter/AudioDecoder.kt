package com.rajatnagpure.pcmplayerconverter.data.converter

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import com.rajatnagpure.pcmplayerconverter.data.local.COPY_BUFFER_BYTES
import com.rajatnagpure.pcmplayerconverter.domain.model.ConversionException
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioDecoder @Inject constructor() {

    /** Whether this phone can turn [inputFile] into PCM. Reads only the file's index, so it's quick. */
    fun canDecode(inputFile: File): Boolean {
        if (PcmSamples.headerOf(inputFile)?.isPlainPcm == true) return true
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(inputFile.absolutePath)
            val mime = extractor.soundTrack()?.let { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
            mime != null && MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
                !codec.isEncoder && codec.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
        } catch (_: Exception) {
            false // the extractor's way of saying that it doesn't know this kind of file
        } finally {
            extractor.release()
        }
    }

    fun decodeToPcm(inputFile: File, outputFile: File): File {
        FileOutputStream(outputFile).use { output ->
            decodeToPcmStream(inputFile, output)
        }
        return outputFile
    }

    /**
     * Decodes [inputFile] to raw PCM and streams it directly to [output], avoiding an extra temp
     * file copy on large recordings. Returns total PCM bytes written.
     */
    fun decodeToPcmStream(inputFile: File, output: OutputStream): Long {
        // A plain WAV already holds PCM, so only its header has to go. A compressed one needs a decoder.
        if (PcmSamples.headerOf(inputFile)?.isPlainPcm == true) {
            return PcmSamples(inputFile).open().use { it.copyTo(output, COPY_BUFFER_BYTES) }
        }

        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(inputFile.absolutePath)
            } catch (e: Exception) {
                throw ConversionException(ConversionException.UNREADABLE_FILE, "Android can't read this kind of file", e)
            }
            val track = extractor.soundTrack() ?: throw ConversionException(ConversionException.NO_SOUND, "There's no sound in this file")
            extractor.selectTrack(track)
            return decode(extractor, extractor.getTrackFormat(track), output)
        } finally {
            extractor.release()
        }
    }

    private fun MediaExtractor.soundTrack(): Int? =
        (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    private fun decode(extractor: MediaExtractor, format: MediaFormat, output: OutputStream): Long {
        val codec = try {
            MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        } catch (e: Exception) {
            throw ConversionException(ConversionException.NO_DECODER, "This phone has no decoder for this kind of sound", e)
        }

        // One piece of encoded sound. Some files, such as WAVs from phone calls, come in larger pieces than the
        // decoder takes at once, so a piece can be passed on in parts.
        val maxPiece = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
        val piece = ByteBuffer.allocateDirect(maxOf(maxPiece, MIN_PIECE_BYTES))
        piece.limit(0)

        val bufferInfo = MediaCodec.BufferInfo()
        val bufferedOut = BufferedOutputStream(output, COPY_BUFFER_BYTES)
        var chunk = ByteArray(16 * 1024)
        var totalWritten = 0L
        var pieceTimeUs = 0L
        var sawInputEOS = false
        var sawOutputEOS = false
        val timeoutUs = 5000L

        try {
            codec.configure(format, null, null, 0)
            codec.start()
            while (!sawOutputEOS) {
                if (!sawInputEOS) {
                    val inputBufferId = codec.dequeueInputBuffer(timeoutUs)
                    if (inputBufferId >= 0) {
                        if (!piece.hasRemaining()) {
                            piece.clear()
                            val size = extractor.readSampleData(piece, 0)
                            piece.position(0)
                            piece.limit(size.coerceAtLeast(0))
                            pieceTimeUs = extractor.sampleTime
                            if (size >= 0) extractor.advance() else sawInputEOS = true
                        }
                        if (sawInputEOS) {
                            codec.queueInputBuffer(inputBufferId, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            val size = moveWhatFits(piece, codec.getInputBuffer(inputBufferId)!!)
                            codec.queueInputBuffer(inputBufferId, 0, size, pieceTimeUs, 0)
                        }
                    }
                }

                var outputBufferId = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                while (outputBufferId >= 0) {
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEOS = true
                    }
                    if (bufferInfo.size > 0) {
                        val outputBuffer = codec.getOutputBuffer(outputBufferId)
                        if (outputBuffer != null) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            if (chunk.size < bufferInfo.size) {
                                chunk = ByteArray(bufferInfo.size)
                            }
                            outputBuffer.get(chunk, 0, bufferInfo.size)
                            bufferedOut.write(chunk, 0, bufferInfo.size)
                            totalWritten += bufferInfo.size
                        }
                    }
                    codec.releaseOutputBuffer(outputBufferId, false)
                    if (sawOutputEOS) break
                    outputBufferId = codec.dequeueOutputBuffer(bufferInfo, 0)
                }
            }
            bufferedOut.flush()
        } catch (e: RuntimeException) {
            // What the codec throws. Trouble with writing the result is an IOException, and passes through.
            throw ConversionException(ConversionException.DECODER_ERROR, "This file seems to be damaged", e)
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return totalWritten
    }

    /** Moves as much of [piece] into [buffer] as fits, without cutting a sample in two. Returns the number of bytes. */
    private fun moveWhatFits(piece: ByteBuffer, buffer: ByteBuffer): Int {
        buffer.clear()
        val part = piece.duplicate()
        if (part.remaining() > buffer.capacity()) part.limit(part.position() + buffer.capacity() / WHOLE_SAMPLES * WHOLE_SAMPLES)
        val size = part.remaining()
        buffer.put(part)
        piece.position(piece.position() + size)
        return size
    }

    private companion object {
        /** Room for the largest frame of any common format. */
        const val MIN_PIECE_BYTES = 1024 * 1024

        /** One sample for all channels can take 1 byte or up to 8 times 4 bytes. All those sizes go into this one. */
        const val WHOLE_SAMPLES = 288
    }
}
