package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader
import com.rajatnagpure.pcmplayerconverter.domain.sample.SampleTune
import com.rajatnagpure.pcmplayerconverter.domain.usecase.PlayAudioUseCase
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
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class ConverterViewModel @Inject constructor(
    private val playAudioUseCase: PlayAudioUseCase,
    private val localFileDataSource: LocalFileDataSource,
    private val application: Application,
    private val conversionEvents: ConversionEvents,
    private val fileInbox: FileInbox,
    private val analytics: AnalyticsTracker
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConverterUiState())
    val uiState: StateFlow<ConverterUiState> = _uiState.asStateFlow()

    private var playbackStartedAt = 0L

    // The file being opened. A newer one wins over one that's still being copied.
    private var importJob: Job? = null

    // The file that the notice asks about
    private var fileInQuestion: IncomingFile? = null

    init {
        // Results are delivered through the in-process ConversionEvents bus and held until shown,
        // so the "completed" message survives ViewModel recreation and never leaks to Generator.
        viewModelScope.launch {
            conversionEvents.results(ConversionOrigin.CONVERTER).collect { onConversionResult(it) }
        }
    }

    private fun onConversionResult(result: ConversionResult) {
        val msg = if (result.success) {
            if (result.outputName != null) "Conversion completed — saved as ${result.outputName}" else "Conversion completed"
        } else {
            "Conversion failed" + (result.errorMessage?.let { ": $it" } ?: "")
        }
        _uiState.value = _uiState.value.copy(
            isConverting = false,
            conversionMessage = msg,
            conversionSucceeded = result.success,
            toastMessage = msg
        )
        conversionEvents.acknowledge(result)
    }

    fun onFileSelected(uri: Uri) = open(uri, AnalyticsEvents.SOURCE_PICKER)

    /** A file from another app or from the Generator tab. */
    fun onFileArrived(file: IncomingFile) {
        fileInbox.take(file)
        open(file.uri, file.source, file.look)
    }

    private fun open(uri: Uri, source: String, knownLook: FileLook? = null) = startOpening {
        val look = knownLook ?: localFileDataSource.look(uri) ?: return@startOpening onCantOpen(source)
        val file = IncomingFile(uri, AppTab.CONVERTER, source, look)
        val isReadable = when (val kind = look.kind) {
            FileKind.Raw -> load(file, if (source == AnalyticsEvents.SOURCE_OTHER_TAB) FileNotice.RAW_ALREADY else null)
            is FileKind.Wav -> openWav(file, kind.header, look.name)
            is FileKind.Encoded -> ask(file, FileNotice.wouldBeNoise(look.name, kind.what))
            is FileKind.NotSound -> ask(file, FileNotice.noSound(look.name, kind.what, FileAction.USE_ANYWAY))
            FileKind.Empty -> ask(file, FileNotice.empty(look.name))
        }
        // Every file that's brought in counts once, also one that doesn't fit. What the Generator passes on was counted there.
        if (isReadable && source != AnalyticsEvents.SOURCE_OTHER_TAB) analytics.logEvent(AnalyticsEvents.FILE_IMPORT, describe(file))
    }

    /** A WAV is raw samples that say how to play them, so nobody has to guess the settings. */
    private suspend fun openWav(file: IncomingFile, header: WavHeader?, name: String): Boolean {
        if (header == null) return load(file) // the header is damaged, but the samples may be fine
        val config = header.applyTo(_uiState.value.audioConfig)
        if (config != null) return load(file, FileNotice.settingsFromFile(config), config)
        val notice = if (header.isPlainPcm) {
            FileNotice.unknownSamples(name, "a ${header.bitsPerSample}-bit WAV file with ${header.channels} channel${if (header.channels == 1) "" else "s"}")
        } else {
            FileNotice.wouldBeNoise(name, "a compressed WAV file")
        }
        return ask(file, notice)
    }

    /** Copies the file into the app and selects it. False if it can't be read. */
    private suspend fun load(file: IncomingFile, notice: FileNotice? = null, config: AudioConfig? = null): Boolean {
        val copy = localFileDataSource.getFileFromUri(file.uri)
        if (copy == null) {
            onCantOpen(file.source)
            return false
        }
        _uiState.value = _uiState.value.copy(
            selectedFile = copy,
            selectedSource = file.source,
            audioConfig = config ?: _uiState.value.audioConfig,
            notice = notice
        )
        return true
    }

    /** Says why the file doesn't fit here, and leaves the choice to the person. What was selected before stays. */
    private fun ask(file: IncomingFile, notice: FileNotice): Boolean {
        fileInQuestion = file
        _uiState.value = _uiState.value.copy(notice = notice)
        analytics.logEvent(AnalyticsEvents.FILE_REFUSED, describe(file) + (AnalyticsEvents.P_ERROR_TYPE to notice.reason))
        return true
    }

    private fun onCantOpen(source: String) {
        _uiState.value = _uiState.value.copy(notice = FileNotice.CANT_OPEN)
        analytics.logEvent(
            AnalyticsEvents.FILE_IMPORT_FAILED,
            mapOf(AnalyticsEvents.P_SOURCE to source, AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_CONVERTER)
        )
    }

    /** The picker was closed without a file. That may be because it doesn't offer the right one. */
    fun onNothingPicked() {
        _uiState.value = _uiState.value.copy(notice = FileNotice.NOTHING_PICKED)
    }

    /** What the person chose under a notice. */
    fun onFileAction(action: FileAction) {
        val file = fileInQuestion ?: return
        when (action) {
            FileAction.DECODE -> {
                _uiState.value = _uiState.value.copy(notice = null)
                analytics.logEvent(AnalyticsEvents.FILE_MOVED, describe(file) + (AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_GENERATOR))
                fileInbox.put(IncomingFile(file.uri, AppTab.GENERATOR, AnalyticsEvents.SOURCE_OTHER_TAB, file.look))
            }
            FileAction.USE_ANYWAY -> {
                analytics.logEvent(AnalyticsEvents.FILE_USED_ANYWAY, describe(file))
                startOpening { load(file) }
            }
            FileAction.CHOOSE_ANOTHER, FileAction.SHOW_ALL -> Unit // the screen opens the picker itself
        }
    }

    /** Opens the app's own tune, for people who have no PCM file at hand. */
    fun openSample() = startOpening {
        try {
            val sample = localFileDataSource.sampleFile()
            _uiState.value = _uiState.value.copy(
                selectedFile = sample,
                selectedSource = AnalyticsEvents.SOURCE_SAMPLE,
                audioConfig = SampleTune.applyTo(_uiState.value.audioConfig),
                notice = FileNotice.SAMPLE
            )
            analytics.logEvent(AnalyticsEvents.SAMPLE_OPENED, mapOf(AnalyticsEvents.P_SCREEN to AnalyticsEvents.SCREEN_CONVERTER))
        } catch (e: IOException) {
            _uiState.value = _uiState.value.copy(notice = FileNotice.NO_ROOM_FOR_SAMPLE)
            analytics.recordNonFatal(e, mapOf("feature" to "sample"))
        }
    }

    private fun startOpening(work: suspend () -> Unit) {
        importJob?.cancel()
        _uiState.value = _uiState.value.copy(isOpening = true, notice = null, errorMessage = null)
        importJob = viewModelScope.launch {
            work()
            _uiState.value = _uiState.value.copy(isOpening = false)
        }
    }

    /** What analytics may know about a file. Never its name. */
    private fun describe(file: IncomingFile): Map<String, Any?> = mapOf(
        AnalyticsEvents.P_SOURCE to file.source,
        AnalyticsEvents.P_TARGET to AnalyticsEvents.SCREEN_CONVERTER,
        AnalyticsEvents.P_FILE_EXT to AnalyticsEvents.extensionOf(file.look?.name),
        AnalyticsEvents.P_SIZE_BUCKET to AnalyticsEvents.sizeBucket(file.look?.size ?: -1)
    )

    fun onNotificationPermissionResult(granted: Boolean) {
        analytics.logEvent(
            AnalyticsEvents.PERMISSION_RESULT,
            mapOf(AnalyticsEvents.P_PERMISSION to "post_notifications", AnalyticsEvents.P_GRANTED to granted)
        )
    }

    fun updateConfig(config: AudioConfig) {
        _uiState.value = _uiState.value.copy(audioConfig = config)
    }

    fun requestSaveFileName() {
        val file = _uiState.value.selectedFile ?: return
        val config = _uiState.value.audioConfig
        val defaultName = "${file.nameWithoutExtension}.${config.outputFormat.extension}"
        // Set flag to true to trigger SideEffect in UI
        _uiState.value = _uiState.value.copy(showSaveDialog = true, suggestedFileName = defaultName)
    }

    fun cancelSave() {
        _uiState.value = _uiState.value.copy(showSaveDialog = false)
        analytics.logEvent(
            AnalyticsEvents.CONVERSION_CANCELLED,
            mapOf(AnalyticsEvents.P_DIRECTION to AnalyticsEvents.DIRECTION_PCM_TO_AUDIO)
        )
    }

    fun saveFileToUri(outUri: Uri) {
        val inFile = _uiState.value.selectedFile ?: return
        val config = _uiState.value.audioConfig
        val source = _uiState.value.selectedSource
        _uiState.value = _uiState.value.copy(showSaveDialog = false, isConverting = true, conversionSucceeded = null)

        val intent = Intent(application, ConversionService::class.java).apply {
            putExtra(ConversionService.EXTRA_IN_FILE, inFile)
            saveTo(outUri)
            putExtra(ConversionService.EXTRA_CONFIG, config)
            putExtra(ConversionService.EXTRA_ORIGIN, ConversionOrigin.CONVERTER.name)
            putExtra(ConversionService.EXTRA_SOURCE, source)
            putExtra(ConversionService.EXTRA_JOB_ID, System.currentTimeMillis())
        }
        
        try {
            ContextCompat.startForegroundService(application, intent)
            _uiState.value = _uiState.value.copy(conversionMessage = "Converting…")
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(
                isConverting = false,
                errorMessage = "Could not start conversion: ${e.message}"
            )
            analytics.recordNonFatal(e, mapOf("feature" to "start_conversion"))
        }
    }

    fun togglePlay() {
        val file = _uiState.value.selectedFile ?: return
        val config = _uiState.value.audioConfig
        viewModelScope.launch {
            if (_uiState.value.isPlaying) {
                playAudioUseCase.stop()
                _uiState.value = _uiState.value.copy(isPlaying = false)
            } else {
                _uiState.value = _uiState.value.copy(isPlaying = true)
                val playbackParams = mapOf(
                    AnalyticsEvents.P_SCREEN to AnalyticsEvents.SCREEN_CONVERTER,
                    AnalyticsEvents.P_SOURCE to _uiState.value.selectedSource
                ) + AnalyticsEvents.settings(config)
                analytics.logEvent(AnalyticsEvents.PLAYBACK_START, playbackParams)
                playbackStartedAt = SystemClock.elapsedRealtime()
                try {
                    playAudioUseCase.play(file, config)
                } catch (e: Exception) {
                    val reason = if (e is FileNotFoundException) "The file is no longer there. Please select it again" else "Playback error: ${e.message}"
                    _uiState.value = _uiState.value.copy(errorMessage = reason)
                    analytics.recordNonFatal(e, mapOf("feature" to "playback"))
                } finally {
                    _uiState.value = _uiState.value.copy(isPlaying = false)
                    analytics.logEvent(
                        AnalyticsEvents.PLAYBACK_STOP,
                        playbackParams + (AnalyticsEvents.P_DURATION_S to (SystemClock.elapsedRealtime() - playbackStartedAt) / 1000)
                    )
                }
            }
        }
    }

    fun clearToastMessage() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }
}

data class ConverterUiState(
    val selectedFile: File? = null,
    /** Where [selectedFile] came from, for analytics. */
    val selectedSource: String? = null,
    val isOpening: Boolean = false,
    val notice: FileNotice? = null,
    val audioConfig: AudioConfig = AudioConfig(),
    val isConverting: Boolean = false,
    val isPlaying: Boolean = false,
    val errorMessage: String? = null,
    val conversionMessage: String? = null,
    val conversionSucceeded: Boolean? = null,
    val toastMessage: String? = null,
    val showSaveDialog: Boolean = false,
    val suggestedFileName: String = ""
)
