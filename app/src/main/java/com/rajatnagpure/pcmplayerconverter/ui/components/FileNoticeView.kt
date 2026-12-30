package com.rajatnagpure.pcmplayerconverter.ui.components
import com.rajatnagpure.pcmplayerconverter.ui.components.AppText as Text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.FileAction
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.FileNotice

/** Says in one line what's up with a file, with a button for each thing that can be done about it. */
@Composable
fun FileNoticeView(notice: FileNotice, onAction: (FileAction) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row {
            Icon(
                imageVector = if (notice.isProblem) Icons.Default.ErrorOutline else Icons.Default.Info,
                contentDescription = null,
                tint = if (notice.isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = notice.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                // Read out when it appears, because nothing else on the screen tells what happened
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        notice.actions.forEach { action ->
            AppButton(
                text = action.label,
                icon = when (action) {
                    FileAction.DECODE -> Icons.Default.Transform
                    FileAction.CHOOSE_ANOTHER, FileAction.SHOW_ALL -> Icons.Default.FileOpen
                    FileAction.USE_ANYWAY -> null
                },
                onClick = { onAction(action) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
