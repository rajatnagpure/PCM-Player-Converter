package com.rajatnagpure.pcmplayerconverter.domain.repository

import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import java.io.File
import java.io.OutputStream

interface AudioRepository {
    suspend fun convertPcm(pcmFile: File, outputFile: File, config: AudioConfig): Result<File>
    suspend fun convertPcmToWavStream(pcmFile: File, output: OutputStream, config: AudioConfig): Result<Long>
    suspend fun convertAudioToPcm(inputFile: File, pcmFile: File): Result<File>
    suspend fun convertAudioToPcmStream(inputFile: File, output: OutputStream): Result<Long>
    suspend fun canConvertToPcm(inputFile: File): Boolean
    suspend fun startRecording(outputFile: File, config: AudioConfig)
    suspend fun stopRecording()
    suspend fun playAudio(file: File, config: AudioConfig) // For raw PCM
    suspend fun stopAudio()
    val amplitudeFlow: kotlinx.coroutines.flow.StateFlow<Float>
}
