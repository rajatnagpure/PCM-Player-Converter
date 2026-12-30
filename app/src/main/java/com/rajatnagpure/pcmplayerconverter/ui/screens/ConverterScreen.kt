package com.rajatnagpure.pcmplayerconverter.ui.screens
import com.rajatnagpure.pcmplayerconverter.ui.components.AppText as Text

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import com.rajatnagpure.pcmplayerconverter.domain.file.ALL_FILE_TYPES
import com.rajatnagpure.pcmplayerconverter.domain.file.SOUND_FILE_TYPES
import com.rajatnagpure.pcmplayerconverter.ui.components.AppButton
import com.rajatnagpure.pcmplayerconverter.ui.components.FileNoticeView
import com.rajatnagpure.pcmplayerconverter.util.rememberNotificationPermissionGate
import com.rajatnagpure.pcmplayerconverter.ui.components.NeuCard
import com.rajatnagpure.pcmplayerconverter.ui.components.AudioConfigSelector
import com.rajatnagpure.pcmplayerconverter.ui.navigation.IncomingFile
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.ConverterUiState
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.ConverterViewModel
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.FileAction
import com.rajatnagpure.pcmplayerconverter.ui.theme.GradientEnd

@Composable
fun ConverterScreen(
    incoming: IncomingFile?,
    viewModel: ConverterViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val scrollState = rememberScrollState()
    val context = LocalContext.current

    LaunchedEffect(incoming) {
        incoming?.let { viewModel.onFileArrived(it) }
    }

    // One-shot toast + bring the result into view, so completion is never missed below the fold
    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
            viewModel.clearToastMessage()
        }
    }
    LaunchedEffect(uiState.notice) {
        if (uiState.notice != null) scrollState.animateScrollTo(0)
    }

    // Ask (once) for notification permission so we can post "Conversion completed"
    val convertWithPermission = rememberNotificationPermissionGate(
        onResult = { viewModel.onNotificationPermissionResult(it) },
        action = { viewModel.requestSaveFileName() }
    )

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> if (uri != null) viewModel.onFileSelected(uri) else viewModel.onNothingPicked() }
    )

    // Launcher for saving the file (Scoped Storage)
    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(uiState.audioConfig.outputFormat.mimeType)
    ) { uri ->
        if (uri != null) {
            viewModel.saveFileToUri(uri)
        } else {
            viewModel.cancelSave()
        }
    }

    if (uiState.showSaveDialog) {
        // Trigger system picker instead of custom dialog
        // Side effect to launch the picker when the state flag is set
        LaunchedEffect(Unit) {
            saveLauncher.launch(uiState.suggestedFileName)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // The buttons stay in view above the tabs if that leaves enough room for the rest. On a small phone, or one
        // that's held sideways, they scroll along.
        val pinActions = maxHeight >= 360.dp

        LaunchedEffect(uiState.conversionMessage) {
            if (uiState.conversionMessage != null && !pinActions) {
                // wait for the status card to be laid out so maxValue includes it
                androidx.compose.runtime.withFrameNanos { }
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // File Selection Section
                NeuCard {
                    Text(
                        text = "Input File",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = GradientEnd,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.isOpening) "Opening…" else uiState.selectedFile?.name ?: "No file selected",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                
                        AppButton(
                            text = "Select",
                            icon = Icons.Default.FileOpen,
                            onClick = { filePickerLauncher.launch(SOUND_FILE_TYPES) },
                            modifier = Modifier.wrapContentSize()
                        )
                    }

                    val notice = uiState.notice
                    if (notice != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        FileNoticeView(notice, onAction = {
                            if (it == FileAction.SHOW_ALL) filePickerLauncher.launch(ALL_FILE_TYPES) else viewModel.onFileAction(it)
                        })
                    }
                    if (uiState.selectedFile == null && !uiState.isOpening && notice?.isProblem != true) {
                        Spacer(modifier = Modifier.height(12.dp))
                        AppButton(
                            text = "Try it with a sample",
                            icon = Icons.Default.MusicNote,
                            onClick = { viewModel.openSample() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
        
                Text(
                    text = "Output Configuration",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp, start = 8.dp)
                )

                NeuCard {
                    AudioConfigSelector(
                        config = uiState.audioConfig,
                        onConfigChange = { viewModel.updateConfig(it) }
                    )
                }

                if (!pinActions) {
                    Spacer(modifier = Modifier.height(16.dp))
                    ConverterActions(uiState, onPlay = { viewModel.togglePlay() }, onConvert = convertWithPermission)
                }
            }

            if (pinActions) {
                ConverterActions(
                    uiState,
                    onPlay = { viewModel.togglePlay() },
                    onConvert = convertWithPermission,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** The two main buttons, and how the conversion is going. */
@Composable
private fun ConverterActions(uiState: ConverterUiState, onPlay: () -> Unit, onConvert: () -> Unit, modifier: Modifier = Modifier) {
    val canStart = uiState.selectedFile != null && !uiState.isConverting && !uiState.isOpening
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (uiState.errorMessage != null) {
            Text(
                text = uiState.errorMessage ?: "",
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        
        uiState.conversionMessage?.let { message ->
            val succeeded = uiState.conversionSucceeded
            val tint = if (succeeded == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            NeuCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp, contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (succeeded != null) {
                        Icon(
                            imageVector = if (succeeded) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = message,
                        color = tint,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (uiState.isConverting) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                color = GradientEnd
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            AppButton(
                text = if (uiState.isPlaying) "Stop" else "Play Input",
                icon = if (uiState.isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                onClick = onPlay,
                enabled = uiState.isPlaying || canStart,
                modifier = Modifier.weight(1f)
            )

            AppButton(
                text = "Convert & Save",
                icon = Icons.Default.Transform,
                onClick = onConvert,
                enabled = canStart,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
