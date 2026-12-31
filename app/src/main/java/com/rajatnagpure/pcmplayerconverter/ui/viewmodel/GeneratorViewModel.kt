package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.local.COPY_BUFFER_BYTES
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.usecase.ConvertAudioToPcmUseCase
import com.rajatnagpure.pcmplayerconverter.domain.usecase.RecordAudioUseCase
import com.rajatnagpure.pcmplayerconverter.service.ConversionEvents
import com.rajatnagpure.pcmplayerconverter.service.ConversionOrigin
import com.rajatnagpure.pcmplayerconverter.service.ConversionResult
import com.rajatnagpure.pcmplayerconverter.service.ConversionService
import com.rajatnagpure.pcmplayerconverter.service.ConversionService.Companion.saveTo
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppTab
import com.rajatnagpure.pcmplayerconverter.ui.navigation.FileInbox
import com.rajatnagpure.pcmplayerconverter.ui.navigation.IncomingFile
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class GeneratorViewModel @Inject constructor(
    private val recordAudioUseCase: RecordAudioUseCase,
    private val convertAudioToPcmUseCase: ConvertAudioToPcmUseCase,
    private val localFileDataSource: LocalFileDataSource,
    private val application: android.app.Application,
    private val conversionEvents: ConversionEvents,
    private val fileInbox: FileInbox,
    private val analytics: AnalyticsTracker
) : ViewModel() {

    // Move UI state declaration before init blocks to ensure it's initialized when collectors run
    private val _uiState = MutableStateFlow(GeneratorUiState())
    val uiState: StateFlow<GeneratorUiState> = _uiState.asStateFlow()

    private var recordingStartedAt = 0L

    // The file being opened. A newer one wins over one that's still being copied.
    private var importJob: Job? = null

    init {
        // Only results of jobs started from this screen
        viewModelScope.launch {
            conversionEvents.results(ConversionOrigin.GENERATOR).collect { onConversionResult(it) }
        }
    }

    init {
        viewModelScope.launch {
            recordAudioUseCase.amplitudeFlow.collect { amp ->
                _uiState.value = _uiState.value.copy(currentAmplitude = amp)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        conversionEvents.setBusy(ConversionEvents.TASK_RECORDING, false)
    }

    private fun onConversionResult(result: ConversionResult) {
        _uiState.value = if (result.success) {
            val msg = if (result.outputName != null) "Conversion completed — saved as ${result.outputName}" else "Conversion completed"
            _uiState.value.copy(isConverting = false, statusMessage = msg, errorMessage = null)
        } else {
            _uiState.value.copy(isConverting = false, statusMessage = null, errorMessage = "Conversion failed" + (result.errorMessage?.let { ": $it" } ?: ""))
        }
        conversionEvents.acknowledge(result)
    }

    fun onRecordPermissionResult(granted: Boolean) {
        analytics.logEvent(
            AnalyticsEvents.PERMISSION_RESULT,
            mapOf(AnalyticsEvents.P_PERMISSION to "record_audio", AnalyticsEvents.P_GRANTED to granted)
        )
        if (granted) toggleRecording()
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        analytics.logEvent(
            AnalyticsEvents.PERMISSION_RESULT,
            mapOf(AnalyticsEvents.P_PERMISSION to "post_notifications", AnalyticsEvents.P_GRANTED to granted)
        )
    }

    fun updateConfig(config: AudioConfig) {
        _uiState.value = _uiState.value.copy(audioConfig = config)
    }

    fun toggleRecording() {
        val config = _uiState.value.audioConfig
        viewModelScope.launch {
            if (_uiState.value.isRecording) {
                recordAudioUseCase.stop()
                conversionEvents.setBusy(ConversionEvents.TASK_RECORDING, false)
                analytics.logEvent(
                    AnalyticsEvents.RECORDING_STOP,
                    AnalyticsEvents.settings(config) + (AnalyticsEvents.P_DURATION_S to (SystemClock.elapsedRealtime() - recordingStartedAt) / 1000)
                )
                val tempFile = _uiState.value.lastRecordedFile
                _uiState.value = _uiState.value.copy(
                    isRecording = false, 
                    showSaveDialog = true,
                    statusMessage = null, // Clear the "Recording..." message
                    tempRecordedFile = tempFile,
                    suggestedFileName = "recorded_audio_${System.currentTimeMillis()}.pcm"
                )
            } else {
                val cacheDir = application.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: application.cacheDir
                val file = File(cacheDir, "temp_recording.pcm")
                _uiState.value = _uiState.value.copy(isRecording = true, statusMessage = "Recording...", lastRecordedFile = file, errorMessage = null)
                conversionEvents.setBusy(ConversionEvents.TASK_RECORDING, true)
                recordingStartedAt = SystemClock.elapsedRealtime()
                analytics.logEvent(AnalyticsEvents.RECORDING_START, AnalyticsEvents.settings(config))
                try {
                    recordAudioUseCase.start(file, config)
                } catch (e: Exception) {
                    _uiState.value = _uiState.value.copy(isRecording = false, errorMessage = "Recording error: ${e.message}")
                    conversionEvents.setBusy(ConversionEvents.TASK_RECORDING, false)
                    analytics.logEvent(
                        AnalyticsEvents.RECORDING_FAILED,
                        AnalyticsEvents.settings(config) + (AnalyticsEvents.P_ERROR_TYPE to AnalyticsEvents.errorType(e))
                    )
                    analytics.recordNonFatal(e, mapOf("feature" to "recording"))
                }
            }
        }
    }

    fun onFileSelectedForConversion(uri: Uri) = open(uri, AnalyticsEvents.SOURCE_PICKER)

    /** A file from another app or from the Converter tab. */
    fun onFileArrived(file: IncomingFile) {
        fileInbox.take(file)
        open(file.uri, file.source, file.look)
    }

    private fun open(uri: Uri, source: String, knownLook: FileLook? = null) {
        importJob?.cancel()
        _uiState.value = _uiState.value.copy(isOpening = true, notice = null, errorMessage = null)
        importJob = viewModelScope.launch {
            val look = knownLook ?: localFileDataSource.look(uri)
            val file = IncomingFile(uri, AppTab.GENERATOR, source, look)
            val isReadable = when (val kind = look?.kind) {
                FileKind.Raw -> passToConverter(file)
                is FileKind.NotSound -> refuse(file, FileNotice.noSound(look.name, kind.what, FileAction.CHOOSE_ANOTHER))
                FileKind.Empty -> refuse(file, FileNotice.empty(look.name, FileAction.CHOOSE_ANOTHER))
                is FileKind.Encoded -> load(file, kind.what)
                is FileKind.Wav -> load(file, "a WAV file")
                null -> false
            }
            if (!isReadable) {
                _uiState.value = _uiState.value.copy(notice = FileNotice.CANT_OPEN)
                analytics.logEvent(
                    AnalyticsEvents.FILE_IMPORT_FAILED,
                    mapOf(AnalyticsEvents.P_SOURCE to source, AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_GENERATOR)
                )
            } else if (source != AnalyticsEvents.SOURCE_OTHER_TAB) {
                // Every file that's brought in counts once, also one that doesn't fit. What the Converter passes on was counted there.
                analytics.logEvent(AnalyticsEvents.FILE_IMPORT, describe(file))
            }
            _uiState.value = _uiState.value.copy(isOpening = false)
        }
    }

    /** Copies the file into the app and selects it, if this phone can decode it. False if it can't be read. */
    private suspend fun load(file: IncomingFile, what: String): Boolean {
        val copy = localFileDataSource.getFileFromUri(file.uri) ?: return false
        if (!convertAudioToPcmUseCase.canConvert(copy)) return refuse(file, FileNotice.cantDecode(copy.name, what))
        _uiState.value = _uiState.value.copy(selectedFileToConvert = copy, selectedSource = file.source)
        return true
    }

    /** Raw PCM needs no decoding, but the Converter can play it and convert it. */
    private fun passToConverter(file: IncomingFile): Boolean {
        analytics.logEvent(AnalyticsEvents.FILE_MOVED, describe(file) + (AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_CONVERTER))
        fileInbox.put(IncomingFile(file.uri, AppTab.CONVERTER, AnalyticsEvents.SOURCE_OTHER_TAB, file.look))
        return true
    }

    private fun refuse(file: IncomingFile, notice: FileNotice): Boolean {
        _uiState.value = _uiState.value.copy(notice = notice)
        analytics.logEvent(AnalyticsEvents.FILE_REFUSED, describe(file) + (AnalyticsEvents.P_ERROR_TYPE to notice.reason))
        return true
    }

    /** What analytics may know about a file. Never its name. */
    private fun describe(file: IncomingFile): Map<String, Any?> = mapOf(
        AnalyticsEvents.P_SOURCE to file.source,
        AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_GENERATOR,
        AnalyticsEvents.P_FILE_EXT to AnalyticsEvents.extensionOf(file.look?.name),
        AnalyticsEvents.P_SIZE_BUCKET to AnalyticsEvents.sizeBucket(file.look?.size ?: -1)
    )

    fun requestPcmSaveFileName() {
        val file = _uiState.value.selectedFileToConvert ?: return
        val suggested = "${file.nameWithoutExtension}.pcm"
        _uiState.value = _uiState.value.copy(showSaveDialog = true, suggestedFileName = suggested, tempRecordedFile = null)
    }

    fun saveFileToUri(outUri: Uri) {
        val tempFile = _uiState.value.tempRecordedFile
        if (tempFile != null) {
            // Saving a recording: direct copy
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                _uiState.value = _uiState.value.copy(showSaveDialog = false, isConverting = true, statusMessage = "Saving...")
                try {
                    application.contentResolver.openOutputStream(outUri)?.use { output ->
                        java.io.FileInputStream(tempFile).use { input ->
                            input.copyTo(output, COPY_BUFFER_BYTES)
                        }
                    }
                    analytics.logEvent(
                        AnalyticsEvents.RECORDING_SAVED,
                        mapOf(AnalyticsEvents.P_SIZE_BUCKET to AnalyticsEvents.sizeBucket(tempFile.length()))
                    )
                    tempFile.delete()
                    _uiState.value = _uiState.value.copy(
                        isConverting = false, 
                        statusMessage = "Recording saved successfully",
                        lastRecordedFile = null, // Clear reference to deleted temp file
                        tempRecordedFile = null
                    )
                } catch (e: Exception) {
                    _uiState.value = _uiState.value.copy(isConverting = false, errorMessage = "Save failed: ${e.message}")
                    analytics.recordNonFatal(e, mapOf("feature" to "save_recording"))
                }
            }
        } else {
            // Saving a conversion - delegate to ConversionService
            val inFile = _uiState.value.selectedFileToConvert ?: return
            _uiState.value = _uiState.value.copy(isConverting = true, showSaveDialog = false, errorMessage = null)

            // start background ConversionService with task AUDIO_TO_PCM
            val intent = android.content.Intent(application, ConversionService::class.java).apply {
                putExtra(ConversionService.EXTRA_IN_FILE, inFile)
                saveTo(outUri)
                putExtra(ConversionService.EXTRA_TASK, ConversionService.TASK_AUDIO_TO_PCM)
                putExtra(ConversionService.EXTRA_ORIGIN, ConversionOrigin.GENERATOR.name)
                putExtra(ConversionService.EXTRA_SOURCE, _uiState.value.selectedSource)
                putExtra(ConversionService.EXTRA_JOB_ID, System.currentTimeMillis())
            }

            try {
                ContextCompat.startForegroundService(application, intent)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isConverting = false,
                    errorMessage = "Could not start conversion: ${e.message}"
                )
                analytics.recordNonFatal(e, mapOf("feature" to "start_audio_to_pcm"))
            }
        }
    }

    fun cancelSave() {
        analytics.logEvent(
            AnalyticsEvents.CONVERSION_CANCELLED,
            mapOf(
                AnalyticsEvents.P_DIRECTION to if (_uiState.value.tempRecordedFile != null) AnalyticsEvents.SOURCE_RECORDING else AnalyticsEvents.DIRECTION_AUDIO_TO_PCM
            )
        )
        _uiState.value.tempRecordedFile?.delete()
        _uiState.value = _uiState.value.copy(showSaveDialog = false, tempRecordedFile = null)
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }

    fun clearErrorMessage() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }
}

data class GeneratorUiState(
    val audioConfig: AudioConfig = AudioConfig(),
    val isRecording: Boolean = false,
    val isConverting: Boolean = false,
    val lastRecordedFile: File? = null,
    val selectedFileToConvert: File? = null,
    /** Where [selectedFileToConvert] came from, for analytics. */
    val selectedSource: String? = null,
    val isOpening: Boolean = false,
    val notice: FileNotice? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val currentAmplitude: Float = 0f,
    val showSaveDialog: Boolean = false,
    val tempRecordedFile: File? = null,
    val suggestedFileName: String = ""
)
