package com.rajatnagpure.pcmplayerconverter.data.repository

import com.rajatnagpure.pcmplayerconverter.data.audio.PcmPlayer
import com.rajatnagpure.pcmplayerconverter.data.audio.PcmRecorder
import com.rajatnagpure.pcmplayerconverter.data.converter.AudioEncoder
import com.rajatnagpure.pcmplayerconverter.data.converter.AudioDecoder
import com.rajatnagpure.pcmplayerconverter.data.converter.PcmConverter
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.ConversionException
import com.rajatnagpure.pcmplayerconverter.domain.repository.AudioRepository
import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class AudioRepositoryImpl @Inject constructor(
    private val pcmConverter: PcmConverter,
    private val audioEncoder: AudioEncoder,
    private val audioDecoder: AudioDecoder,
    private val pcmPlayer: PcmPlayer,
    private val pcmRecorder: PcmRecorder
) : AudioRepository {

    override suspend fun convertPcm(pcmFile: File, outputFile: File, config: AudioConfig): Result<File> {
        return withContext(Dispatchers.IO) {
            try {
                if (!pcmFile.exists()) {
                    return@withContext Result.failure(inputMissing())
                }
                
                val resultFile = when (config.outputFormat) {
                    com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat.WAV -> 
                        pcmConverter.rawToWave(config, pcmFile, outputFile)
                    com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat.M4A,
                    com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat.FLAC ->
                        audioEncoder.encode(config, pcmFile, outputFile)
                }
                Result.success(resultFile)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override suspend fun convertPcmToWavStream(pcmFile: File, output: OutputStream, config: AudioConfig): Result<Long> {
        return withContext(Dispatchers.IO) {
            try {
                if (!pcmFile.exists()) {
                    return@withContext Result.failure(inputMissing())
                }
                Result.success(pcmConverter.rawToWaveStream(config, pcmFile, output))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override suspend fun convertAudioToPcm(inputFile: File, pcmFile: File): Result<File> {
        return withContext(Dispatchers.IO) {
            try {
                if (!inputFile.exists()) {
                    return@withContext Result.failure(inputMissing())
                }
                val resultFile = audioDecoder.decodeToPcm(inputFile, pcmFile)
                Result.success(resultFile)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override suspend fun convertAudioToPcmStream(inputFile: File, output: OutputStream): Result<Long> {
        return withContext(Dispatchers.IO) {
            try {
                if (!inputFile.exists()) {
                    return@withContext Result.failure(inputMissing())
                }
                Result.success(audioDecoder.decodeToPcmStream(inputFile, output))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override suspend fun canConvertToPcm(inputFile: File): Boolean =
        withContext(Dispatchers.IO) { audioDecoder.canDecode(inputFile) }

    /** The app keeps its copies in the cache, which Android may empty at any time. */
    private fun inputMissing() =
        ConversionException(ConversionException.INPUT_MISSING, "The file is no longer there. Please select it again")

    override suspend fun startRecording(outputFile: File, config: AudioConfig) {
        pcmRecorder.startRecording(outputFile, config)
    }

    override suspend fun stopRecording() {
        pcmRecorder.stopRecording()
    }

    override suspend fun playAudio(file: File, config: AudioConfig) {
        pcmPlayer.play(file, config)
    }

    override suspend fun stopAudio() {
        pcmPlayer.stop()
    }

    override val amplitudeFlow: kotlinx.coroutines.flow.StateFlow<Float> = pcmRecorder.amplitudeFlow
}
