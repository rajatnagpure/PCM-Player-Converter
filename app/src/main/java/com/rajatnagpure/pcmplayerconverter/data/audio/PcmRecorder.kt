package com.rajatnagpure.pcmplayerconverter.data.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PcmRecorder @Inject constructor() {

    private var recorder: AudioRecord? = null
    @Volatile
    private var isRecording = false
    
    private val _amplitude = kotlinx.coroutines.flow.MutableStateFlow(0f)
    val amplitudeFlow: kotlinx.coroutines.flow.StateFlow<Float> = _amplitude

    @SuppressLint("MissingPermission")
    suspend fun startRecording(outputFile: File, config: AudioConfig) {
        withContext(Dispatchers.IO) {
            if (isRecording) stopRecording()

            val channelConfig = if (config.channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO
            val encoding = when (config.encoding) {
                PcmEncoding.BIT_8 -> AudioFormat.ENCODING_PCM_8BIT
                PcmEncoding.BIT_16 -> AudioFormat.ENCODING_PCM_16BIT
                PcmEncoding.FLOAT_32 -> AudioFormat.ENCODING_PCM_FLOAT
            }

            val minBufferSize = AudioRecord.getMinBufferSize(config.sampleRate, channelConfig, encoding)
            val bufferSize = if (minBufferSize > 0) minBufferSize * 2 else config.sampleRate * 2

            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                config.sampleRate,
                channelConfig,
                encoding,
                bufferSize
            )

            if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
                throw Exception("AudioRecord initialization failed. Ensure your device microphone is available and supports sample rate ${config.sampleRate}Hz.")
            }

            recorder?.startRecording()
            if (recorder?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw Exception("Failed to start recording. The microphone might be in use by another application.")
            }
            isRecording = true

            val outputStream = FileOutputStream(outputFile)
            val buffer = ByteArray(bufferSize)

            try {
                while (isRecording) {
                    val read = recorder?.read(buffer, 0, buffer.size) ?: 0
                    if (read > 0) {
                        outputStream.write(buffer, 0, read)
                        _amplitude.value = peakAmplitude(buffer, read, config.encoding)
                    } else if (read < 0) {
                        android.util.Log.e("PcmRecorder", "AudioRecord read error: $read")
                        if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                outputStream.close()
            }
        }
    }

    fun stopRecording() {
        isRecording = false
        try {
            recorder?.stop()
            recorder?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        recorder = null
        _amplitude.value = 0f
    }

    internal companion object {
        fun peakAmplitude(buffer: ByteArray, read: Int, encoding: PcmEncoding): Float = when (encoding) {
            PcmEncoding.BIT_8 -> {
                var max = 0
                for (i in 0 until read) {
                    val v = kotlin.math.abs((buffer[i].toInt() and 0xFF) - 128)
                    if (v > max) max = v
                }
                (max / 128f).coerceIn(0f, 1f)
            }
            PcmEncoding.BIT_16 -> {
                var max = 0
                var i = 0
                while (i + 1 < read) {
                    val sample = (buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)
                    val v = kotlin.math.abs(sample)
                    if (v > max) max = v
                    i += 2
                }
                (max / 32768f).coerceIn(0f, 1f)
            }
            PcmEncoding.FLOAT_32 -> {
                var max = 0f
                var i = 0
                while (i + 3 < read) {
                    val bits = (buffer[i].toInt() and 0xFF) or
                        ((buffer[i + 1].toInt() and 0xFF) shl 8) or
                        ((buffer[i + 2].toInt() and 0xFF) shl 16) or
                        ((buffer[i + 3].toInt() and 0xFF) shl 24)
                    val v = kotlin.math.abs(Float.fromBits(bits))
                    if (v.isFinite() && v > max) max = v
                    i += 4
                }
                max.coerceIn(0f, 1f)
            }
        }
    }
}
