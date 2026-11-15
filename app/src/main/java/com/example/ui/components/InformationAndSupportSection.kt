package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

sealed class InfoSheetType {
    object About : InfoSheetType()
    object Privacy : InfoSheetType()
    object Licenses : InfoSheetType()
    object Documentation : InfoSheetType()
    object ContactSupport : InfoSheetType()
}

private data class BuildMetaInfo(
    val versionName: String,
    val buildNumber: String
)

private fun readAppBuildMeta(context: Context): BuildMetaInfo {
    val pkgInfo = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
    } catch (_: Exception) {
        null
    }

    val resolvedVersion = pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
    val resolvedCode = if (pkgInfo != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode.toString()
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toString()
        }
    } else {
        BuildConfig.VERSION_CODE.toString()
    }
    return BuildMetaInfo(
        versionName = resolvedVersion,
        buildNumber = "$resolvedCode (${BuildConfig.BUILD_TYPE})"
    )
}

@Composable
fun InformationAndSupportSection(
    modifier: Modifier = Modifier
) {
    var activeSheet by remember { mutableStateOf<InfoSheetType?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "INFORMATION & SUPPORT",
            color = ElectricCyan,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(4.dp)
        ) {
            Column {
                InfoItemRow(
                    icon = Icons.Default.Info,
                    title = "About Auris",
                    subtitle = "App identity, dynamic version, build and architecture",
                    onClick = { activeSheet = InfoSheetType.About }
                )

                HorizontalDivider(color = GlassBorder)

                InfoItemRow(
                    icon = Icons.Default.Lock,
                    title = "Privacy Policy",
                    subtitle = "Zero telemetry, local media access & device permissions",
                    onClick = { activeSheet = InfoSheetType.Privacy }
                )

                HorizontalDivider(color = GlassBorder)

                InfoItemRow(
                    icon = Icons.Default.Code,
                    title = "Open-Source Licenses",
                    subtitle = "AndroidX, Jetpack Compose, Kotlin Coroutines & Room notices",
                    onClick = { activeSheet = InfoSheetType.Licenses }
                )

                HorizontalDivider(color = GlassBorder)

                InfoItemRow(
                    icon = Icons.Default.Description,
                    title = "References & Documentations",
                    subtitle = "Official AAudio, AudioTrack, MediaCodec, Room & Compose docs",
                    onClick = { activeSheet = InfoSheetType.Documentation }
                )

                HorizontalDivider(color = GlassBorder)

                InfoItemRow(
                    icon = Icons.AutoMirrored.Filled.Help,
                    title = "Contact Developer",
                    subtitle = "Direct Support and Bug Reporting",
                    onClick = { activeSheet = InfoSheetType.ContactSupport }
                )
            }
        }
    }

    activeSheet?.let { sheet ->
        InfoDetailBottomSheet(
            sheetType = sheet,
            onDismiss = { activeSheet = null }
        )
    }
}

@Composable
private fun InfoItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(20.dp)
            )

            Column {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoDetailBottomSheet(
    sheetType: InfoSheetType,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val buildMeta = remember(context) { readAppBuildMeta(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (sheetType) {
                        InfoSheetType.About -> "ABOUT AURIS"
                        InfoSheetType.Privacy -> "PRIVACY POLICY"
                        InfoSheetType.Licenses -> "OPEN-SOURCE LICENSES"
                        InfoSheetType.Documentation -> "REFERENCES & DOCUMENTATION"
                        InfoSheetType.ContactSupport -> "CONTACT DEVELOPER"
                    },
                    color = ElectricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 10.dp))

            when (sheetType) {
                InfoSheetType.About -> {
                    InfoParagraphTitle("Application Overview")
                    InfoDetailRow("Application", "Auris")
                    InfoDetailRow("Version", buildMeta.versionName)
                    InfoDetailRow("Build", buildMeta.buildNumber)
                    InfoDetailRow("Developer", "Arvin Escobar")
                    InfoDetailRow("Platform", "Android (API ${Build.VERSION.SDK_INT})")
                    InfoDetailRow("Architecture", "MVVM • Kotlin Coroutines • Jetpack Compose")
                    InfoDetailRow("Audio Core", "AAudio MMAP Exclusive & AudioTrack Direct HAL")

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Description:\nAuris is an offline-first Android music player engineered for clean local playback, direct HAL & Bluetooth A2DP path reporting, 64-bit parametric DSP & 4-stem acoustics processing, and zero cloud telemetry.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 18.sp
                    )
                }

                InfoSheetType.Privacy -> {
                    InfoParagraphTitle("Local Storage, Permissions & Zero Telemetry")
                    Text(
                        text = "1. Local Media Scanning:\nAuris requests READ_MEDIA_AUDIO (or READ_EXTERNAL_STORAGE on Android 12 and below) solely to scan local folders you choose and read embedded metadata and album artwork. Audio files never leave your device.\n\n" +
                               "2. On-Device Database & Bounded Cache:\nYour indexed library, custom playlists, track bookmarks, and custom DSP presets are stored locally inside an app-private Room SQLite database. Decoded album artwork is cached in a bounded local cache directory and trimmed automatically under system memory pressure.\n\n" +
                               "3. Background Playback & System Controls:\nFOREGROUND_SERVICE_MEDIA_PLAYBACK, POST_NOTIFICATIONS, WAKE_LOCK, and MODIFY_AUDIO_SETTINGS are used exclusively for gapless playback stability, lockscreen/notification media controls, and active output volume synchronization.\n\n" +
                               "4. Zero Analytics & Explicit External Links:\nAuris collects zero usage analytics, crash telemetry, or tracking identifiers and makes zero background network requests. External documentation, license links, and the developer GitHub profile open in your browser only when you tap them.",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 19.sp
                    )
                }

                InfoSheetType.Licenses -> {
                    InfoParagraphTitle("Open-Source Dependencies Used in Auris")
                    ClickableReferenceCard(
                        title = "AndroidX Core, Activity, Lifecycle & Jetpack Compose",
                        badge = "Apache License 2.0",
                        subtitle = "Copyright (c) The Android Open Source Project.\nLicensed under the Apache License, Version 2.0. Provides Material 3 UI, Compose runtime, lifecycle state, and edge-to-edge integration.",
                        urlLabel = "https://developer.android.com/jetpack",
                        onClick = { openExternalUrl(context, "https://developer.android.com/jetpack") }
                    )
                    ClickableReferenceCard(
                        title = "Kotlin Coroutines & Flow",
                        badge = "Apache License 2.0",
                        subtitle = "Copyright (c) JetBrains s.r.o.\nLicensed under the Apache License, Version 2.0. Powers asynchronous audio playback scheduling, media scanning, and reactive UI state flows.",
                        urlLabel = "https://kotlinlang.org/docs/coroutines-overview.html",
                        onClick = { openExternalUrl(context, "https://kotlinlang.org/docs/coroutines-overview.html") }
                    )
                    ClickableReferenceCard(
                        title = "AndroidX Room Persistence Library",
                        badge = "Apache License 2.0",
                        subtitle = "Copyright (c) The Android Open Source Project.\nLicensed under the Apache License, Version 2.0. Provides local SQLite storage for indexed tracks, playlists, bookmarks, and DSP presets.",
                        urlLabel = "https://developer.android.com/training/data-storage/room",
                        onClick = { openExternalUrl(context, "https://developer.android.com/training/data-storage/room") }
                    )
                    ClickableReferenceCard(
                        title = "Material Symbols & Icons Extended",
                        badge = "Apache License 2.0",
                        subtitle = "Copyright (c) Google LLC.\nLicensed under the Apache License, Version 2.0. Provides vector iconography across playback, library, acoustics, and engine controls.",
                        urlLabel = "https://fonts.google.com/icons",
                        onClick = { openExternalUrl(context, "https://fonts.google.com/icons") }
                    )
                }

                InfoSheetType.Documentation -> {
                    InfoParagraphTitle("Official Technical References")
                    ClickableReferenceCard(
                        title = "AAudio High-Performance Audio",
                        badge = "Android NDK",
                        subtitle = "Official guide to AAudio low-latency streams, MMAP exclusive buffer sharing, and hardware burst sizing.",
                        urlLabel = "https://developer.android.com/ndk/guides/audio/aaudio/aaudio",
                        onClick = { openExternalUrl(context, "https://developer.android.com/ndk/guides/audio/aaudio/aaudio") }
                    )
                    ClickableReferenceCard(
                        title = "AudioTrack & Direct Output",
                        badge = "Android SDK",
                        subtitle = "Platform PCM audio output API supporting native sample rates, 16/24/32-bit float encodings, and performance modes.",
                        urlLabel = "https://developer.android.com/reference/android/media/AudioTrack",
                        onClick = { openExternalUrl(context, "https://developer.android.com/reference/android/media/AudioTrack") }
                    )
                    ClickableReferenceCard(
                        title = "MediaCodec & MediaExtractor",
                        badge = "Android Media",
                        subtitle = "Hardware-accelerated container demuxing and PCM audio decoding for FLAC, WAV, MP3, AAC/M4A, OGG Vorbis, and Opus.",
                        urlLabel = "https://developer.android.com/reference/android/media/MediaCodec",
                        onClick = { openExternalUrl(context, "https://developer.android.com/reference/android/media/MediaCodec") }
                    )
                    ClickableReferenceCard(
                        title = "Room Persistence Library",
                        badge = "Jetpack",
                        subtitle = "Compile-time verified SQLite queries and reactive Flow streams for local track, playlist, and bookmark persistence.",
                        urlLabel = "https://developer.android.com/training/data-storage/room",
                        onClick = { openExternalUrl(context, "https://developer.android.com/training/data-storage/room") }
                    )
                    ClickableReferenceCard(
                        title = "Jetpack Compose & Material 3",
                        badge = "UI Toolkit",
                        subtitle = "Declarative UI architecture and Material Design 3 adaptive components powering Auris.",
                        urlLabel = "https://developer.android.com/develop/ui/compose",
                        onClick = { openExternalUrl(context, "https://developer.android.com/develop/ui/compose") }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    InfoParagraphTitle("Supported Local Audio Formats")
                    Text(
                        text = "FLAC, WAV, MP3, AAC / M4A, OGG Vorbis, and Opus.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = PlusJakartaSans
                    )
                }

                InfoSheetType.ContactSupport -> {
                    InfoParagraphTitle("Direct Support and Bug Reporting")
                    Text(
                        text = "For questions, feedback, feature suggestions, or bug reports, you can contact the developer through GitHub.",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 19.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NoirSecondarySurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Developer",
                                color = TextTertiary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Arvin Escobar",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "https://github.com/arvinfescobar",
                                color = ElectricCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Button(
                        onClick = {
                            openExternalUrl(context, "https://github.com/arvinfescobar")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_developer_github_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = NoirPitchBlack,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Open Developer GitHub",
                            color = NoirPitchBlack,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "No browser found to open link", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun InfoParagraphTitle(title: String) {
    Text(
        text = title,
        color = TextPrimary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = PlusJakartaSans,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun InfoDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = TextSecondary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun ClickableReferenceCard(
    title: String,
    badge: String,
    subtitle: String,
    urlLabel: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NoirSecondarySurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = ElectricCyan,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = badge,
                    color = TextTertiary,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans,
                lineHeight = 16.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Text(
                    text = urlLabel,
                    color = ElectricCyan.copy(alpha = 0.85f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open link",
                    tint = ElectricCyan,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
