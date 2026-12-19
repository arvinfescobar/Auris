package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.backup.CinencciBackupManager
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupAndRestoreCard(
    statusMessage: String?,
    isBusy: Boolean,
    isError: Boolean = false,
    onExportToUri: (Uri) -> Unit,
    onImportFromUri: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val metrics = rememberEngineTypeMetrics()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportToUri(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportFromUri(uri)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
            .padding(horizontal = metrics.cardPaddingHorizontal, vertical = metrics.cardPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(metrics.itemSpacing)
    ) {
        Text(
            text = "Local JSON archive for Engine, DSP presets, playlists & radio.",
            color = palette.textSecondary,
            fontSize = metrics.metaSize,
            lineHeight = metrics.metaLineHeight,
            fontFamily = PlusJakartaSans
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(metrics.itemSpacing),
            verticalArrangement = Arrangement.spacedBy(metrics.itemSpacing)
        ) {
            Button(
                onClick = { exportLauncher.launch(CinencciBackupManager.DEFAULT_BACKUP_FILENAME) },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.electricCyan,
                    contentColor = palette.accentOnPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("backup_export_button")
            ) {
                Text(
                    text = if (isBusy) "Working..." else "Export Backup",
                    fontSize = metrics.actionLabelSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }

            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("backup_import_button")
            ) {
                Text(
                    text = "Restore Backup",
                    color = palette.electricCyan,
                    fontSize = metrics.actionLabelSize,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage,
                color = if (isError) palette.errorRed else palette.bitPerfectEmerald,
                fontSize = metrics.metaSize,
                lineHeight = metrics.metaLineHeight,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.testTag("backup_status_message")
            )
        }
    }
}
