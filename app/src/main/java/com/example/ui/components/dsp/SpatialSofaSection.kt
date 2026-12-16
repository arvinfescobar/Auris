package com.example.ui.components.dsp

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.spatial.SpatialRuntimeState
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpatialSofaSection(
    spatialRuntimeState: SpatialRuntimeState,
    onLoadCustomSofa: (Uri, String?) -> Unit,
    onClearCustomSofa: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val context = LocalContext.current
    var sofaLoadFeedback by remember { mutableStateOf<String?>(null) }

    val sofaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            var displayName = uri.lastPathSegment ?: "custom_hrtf.sofa"
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                }
            } catch (_: Exception) {}
            if (!displayName.lowercase(Locale.US).endsWith(".sofa")) {
                sofaLoadFeedback = "Rejected '$displayName': only .sofa HRTF files are supported."
            } else {
                sofaLoadFeedback = null
                onLoadCustomSofa(uri, displayName)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.secondarySurface)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("spatial_sofa_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.widthIn(min = 180.dp).padding(end = 8.dp)) {
                Text(
                    text = "Dedicated SOFA HRTF Engine",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                val sofa = spatialRuntimeState.sofaStatus
                val importErr = spatialRuntimeState.sofaImportError
                val activeSizeSuffix = if (spatialRuntimeState.sofaFileSizeBytes > 0L) {
                    val sizeMb = spatialRuntimeState.sofaFileSizeBytes / (1024f * 1024f)
                    if (sizeMb >= 1f) String.format(Locale.US, " • %.1f MB", sizeMb) else ""
                } else ""
                val rLabel = if (sofa.numReceivers == 1) "Directivity R=1" else "${sofa.numReceivers} ears"
                Text(
                    text = when {
                        spatialRuntimeState.isLoadingSofa -> "Importing & streaming .SOFA dataset..."
                        sofaLoadFeedback != null -> sofaLoadFeedback!!
                        importErr.isNotBlank() -> importErr
                        !sofa.isValid && sofa.errorMessage.isNotBlank() -> sofa.errorMessage
                        sofa.isCustomLoaded -> "${spatialRuntimeState.activeSofaName.ifBlank { "Custom" }} • ${sofa.numMeasurements} dirs • $rLabel • ${sofa.irLength} taps @ ${sofa.sampleRate} Hz$activeSizeSuffix"
                        else -> "Standalone .SOFA HRIR convolution • Built-in KEMAR Minimal-Phase Dataset"
                    },
                    color = when {
                        spatialRuntimeState.isLoadingSofa -> palette.electricCyan
                        sofaLoadFeedback != null || importErr.isNotBlank() || !sofa.isValid -> palette.tubeAmber
                        else -> palette.textSecondary
                    },
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { sofaPickerLauncher.launch(arrayOf("*/*")) },
                    enabled = !spatialRuntimeState.isLoadingSofa,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("spatial_sofa_load_button")
                ) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = "Load SOFA HRTF",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (spatialRuntimeState.isLoadingSofa) "Loading..." else "Load .SOFA",
                        color = palette.electricCyan,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                if (spatialRuntimeState.sofaStatus.isCustomLoaded && !spatialRuntimeState.isLoadingSofa) {
                    IconButton(
                        onClick = {
                            sofaLoadFeedback = null
                            onClearCustomSofa()
                        },
                        modifier = Modifier.size(48.dp).testTag("spatial_sofa_clear_button")
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Clear Custom SOFA",
                            tint = palette.tubeAmber,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        if (spatialRuntimeState.isLoadingSofa) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(2.dp))
                    .testTag("spatial_sofa_loading_indicator"),
                color = palette.electricCyan,
                trackColor = palette.interactiveSurface
            )
        }
        val sofaNote = spatialRuntimeState.telemetry.validationWarning
        if (sofaNote.isNotBlank() && spatialRuntimeState.sofaStatus.isCustomLoaded && !spatialRuntimeState.isLoadingSofa) {
            Text(
                text = sofaNote,
                color = palette.textTertiary,
                fontSize = 10.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.testTag("spatial_sofa_validation_note")
            )
        }
    }
}
