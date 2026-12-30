package com.rajatnagpure.pcmplayerconverter.data.converter

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat
import com.rajatnagpure.pcmplayerconverter.domain.model.ConversionException
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioEncoder @Inject constructor() {

    fun encode(config: AudioConfig, pcmFile: File, outputFile: File): File {
        if (!pcmFile.exists()) {
            throw ConversionException(ConversionException.INPUT_MISSING, "The file is no longer there. Please select it again")
        }
        require(config.sampleRate > 0) { "Sample rate must be positive" }

        val isFlac = config.outputFormat == AudioOutputFormat.FLAC
        val mimeType = when (config.outputFormat) {
            AudioOutputFormat.M4A -> "audio/mp4a-latm"
            AudioOutputFormat.FLAC -> "audio/flac"
            else -> throw IllegalArgumentException("Unsupported format")
        }

        val codec = MediaCodec.createEncoderByType(mimeType)
        val format = MediaFormat.createAudioFormat(mimeType, config.sampleRate, config.channels)

        if (config.outputFormat == AudioOutputFormat.M4A) {
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            if (config.enableVbr) {
                format.setInteger(MediaFormat.KEY_BIT_RATE, 192000)
                format.setInteger("bitrate-mode", MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            } else {
                format.setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            }
        } else if (isFlac) {
            format.setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        }

        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        // Android's FLAC MediaCodec emits a native fLaC header (CODEC_CONFIG) followed by raw FLAC
        // frames, whereas MediaMuxer's MPEG-4 container rejects FLAC tracks on Android 10+.
        val muxer = if (isFlac) null else MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val rawOut = if (isFlac) BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024) else null
        var rawCopyBuf = ByteArray(16 * 1024)
        var trackIndex = -1
        var muxerStarted = false
        var wroteFlacHeader = false

        val bufferInfo = MediaCodec.BufferInfo()
        val fis = PcmSamples(pcmFile).open()
        // Align read chunk to input frame size so every read contains whole samples.
        val inputBytesPerFrame = config.channels * (config.encoding.bitDepth / 8)
        val readBufferSize = (8192 / inputBytesPerFrame) * inputBytesPerFrame
        val readBuffer = ByteArray(readBufferSize)
        val pcm16Buffer = ByteArray(readBufferSize * 2) // 8-bit -> 16-bit doubles byte count
        val pcm16BytesPerFrame = 2 * config.channels
        var pcm16BytesQueued = 0L
        var inputDone = false
        var outputDone = false
        val timeoutUs = 10000L

        try {
            while (!outputDone) {
                var fedEncoder = false
                if (!inputDone) {
                    val inputBufferId = codec.dequeueInputBuffer(0)
                    if (inputBufferId >= 0) {
                        fedEncoder = true
                        val inputBuffer = codec.getInputBuffer(inputBufferId)
                        val read = fis.read(readBuffer)
                        val presentationTimeUs = pcm16BytesQueued / pcm16BytesPerFrame * 1_000_000L / config.sampleRate
                        if (read == -1) {
                            codec.queueInputBuffer(inputBufferId, 0, 0, presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val feedBytes: ByteArray
                            val feedLen: Int
                            if (config.encoding == PcmEncoding.BIT_16) {
                                feedBytes = readBuffer
                                feedLen = read
                            } else {
                                feedBytes = pcm16Buffer
                                feedLen = toPcm16Le(readBuffer, read, config.encoding, pcm16Buffer)
                            }
                            inputBuffer?.clear()
                            inputBuffer?.put(feedBytes, 0, feedLen)
                            codec.queueInputBuffer(inputBufferId, 0, feedLen, presentationTimeUs, 0)
                            pcm16BytesQueued += feedLen
                        }
                    }
                }

                var outputBufferId = codec.dequeueOutputBuffer(bufferInfo, if (fedEncoder) 0 else timeoutUs)
                while (outputBufferId >= 0) {
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (isFlac) {
                        if (bufferInfo.size > 0) {
                            val outputBuffer = codec.getOutputBuffer(outputBufferId)
                            if (outputBuffer != null) {
                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                if (rawCopyBuf.size < bufferInfo.size) {
                                    rawCopyBuf = ByteArray(bufferInfo.size)
                                }
                                outputBuffer.get(rawCopyBuf, 0, bufferInfo.size)
                                rawOut!!.write(rawCopyBuf, 0, bufferInfo.size)
                                if (isConfig) wroteFlacHeader = true
                            }
                        }
                    } else {
                        if (isConfig) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size != 0) {
                            if (!muxerStarted) {
                                throw Exception("Muxer not started")
                            }
                            val outputBuffer = codec.getOutputBuffer(outputBufferId)
                            outputBuffer?.position(bufferInfo.offset)
                            outputBuffer?.limit(bufferInfo.offset + bufferInfo.size)
                            muxer!!.writeSampleData(trackIndex, outputBuffer!!, bufferInfo)
                        }
                    }

                    codec.releaseOutputBuffer(outputBufferId, false)

                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                        break
                    }
                    outputBufferId = codec.dequeueOutputBuffer(bufferInfo, 0)
                }

                if (outputBufferId == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val newFormat = codec.outputFormat
                    if (isFlac) {
                        if (!wroteFlacHeader) {
                            val csd0 = newFormat.getByteBuffer("csd-0")
                            if (csd0 != null && csd0.remaining() > 0) {
                                val header = ByteArray(csd0.remaining())
                                csd0.duplicate().get(header)
                                rawOut!!.write(header)
                                wroteFlacHeader = true
                            }
                        }
                    } else {
                        if (muxerStarted) {
                            throw Exception("format changed twice")
                        }
                        trackIndex = muxer!!.addTrack(newFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
            }
            rawOut?.flush()
        } finally {
            fis.close()
            try { rawOut?.close() } catch (e: Exception) { e.printStackTrace() }
            try {
                codec.stop()
                codec.release()
            } catch (e: Exception) { e.printStackTrace() }
            if (muxer != null) {
                try {
                    if (muxerStarted) {
                        muxer.stop()
                    }
                    muxer.release()
                } catch (e: Exception) { e.printStackTrace() }
            }
        }

        if (isFlac) {
            patchFlacTotalSamples(outputFile, pcm16BytesQueued / pcm16BytesPerFrame)
        }

        return outputFile
    }

    companion object {
        /**
         * Converts unsigned 8-bit PCM or 32-bit IEEE float LE PCM into signed 16-bit LE PCM
         * expected by Android's AAC and FLAC MediaCodec encoders. Returns bytes written to [out].
         */
        internal fun toPcm16Le(input: ByteArray, length: Int, encoding: PcmEncoding, out: ByteArray): Int {
            return when (encoding) {
                PcmEncoding.BIT_16 -> {
                    System.arraycopy(input, 0, out, 0, length)
                    length
                }
                PcmEncoding.BIT_8 -> {
                    var outIdx = 0
                    for (i in 0 until length) {
                        val s16 = ((input[i].toInt() and 0xFF) - 128) shl 8
                        out[outIdx++] = (s16 and 0xFF).toByte()
                        out[outIdx++] = ((s16 shr 8) and 0xFF).toByte()
                    }
                    outIdx
                }
                PcmEncoding.FLOAT_32 -> {
                    var outIdx = 0
                    var i = 0
                    while (i + 3 < length) {
                        val bits = (input[i].toInt() and 0xFF) or
                            ((input[i + 1].toInt() and 0xFF) shl 8) or
                            ((input[i + 2].toInt() and 0xFF) shl 16) or
                            ((input[i + 3].toInt() and 0xFF) shl 24)
                        val clamped = Float.fromBits(bits).coerceIn(-1f, 1f)
                        val s16 = (clamped * 32767f).toInt().coerceIn(-32768, 32767)
                        out[outIdx++] = (s16 and 0xFF).toByte()
                        out[outIdx++] = ((s16 shr 8) and 0xFF).toByte()
                        i += 4
                    }
                    outIdx
                }
            }
        }

        /** Writes the 36-bit total sample count into a native FLAC STREAMINFO block so players show duration. */
        internal fun patchFlacTotalSamples(file: File, totalSamples: Long) {
            if (totalSamples <= 0L || file.length() < 42L) return
            RandomAccessFile(file, "rw").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                if (String(magic, Charsets.US_ASCII) != "fLaC") return
                raf.seek(21)
                val b21 = raf.read()
                if (b21 < 0) return
                val masked = (b21 and 0xF0) or ((totalSamples ushr 32).toInt() and 0x0F)
                raf.seek(21)
                raf.write(masked)
                raf.write(((totalSamples ushr 24) and 0xFF).toInt())
                raf.write(((totalSamples ushr 16) and 0xFF).toInt())
                raf.write(((totalSamples ushr 8) and 0xFF).toInt())
                raf.write((totalSamples and 0xFF).toInt())
            }
        }
    }
}
