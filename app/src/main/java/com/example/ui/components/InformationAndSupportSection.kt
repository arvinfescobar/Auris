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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material.icons.filled.MenuBook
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

sealed class InfoSheetType {
    object About : InfoSheetType()
    object Glossary : InfoSheetType()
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
    val palette = CinencciColors
    var activeSheet by remember { mutableStateOf<InfoSheetType?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "INFORMATION & SUPPORT",
            color = palette.electricCyan,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
                .padding(4.dp)
        ) {
            Column {
                InfoItemRow(
                    icon = Icons.Default.Info,
                    title = "About Cinencci",
                    subtitle = "App identity, version, USB DAC, ASCA & hybrid scanner architecture",
                    onClick = { activeSheet = InfoSheetType.About },
                    testTag = "info_about_row"
                )

                HorizontalDivider(color = palette.glassBorder)

                InfoItemRow(
                    icon = Icons.Default.MenuBook,
                    title = "Audio Engineering Glossary",
                    subtitle = "Searchable A–E reference for Cinencci audio engine, ASCA & DSP terms",
                    onClick = { activeSheet = InfoSheetType.Glossary },
                    testTag = "info_glossary_row"
                )

                HorizontalDivider(color = palette.glassBorder)

                InfoItemRow(
                    icon = Icons.Default.Lock,
                    title = "Privacy Policy",
                    subtitle = "Zero telemetry, local storage, UAC inspection & radio directory requests",
                    onClick = { activeSheet = InfoSheetType.Privacy },
                    testTag = "info_privacy_row"
                )

                HorizontalDivider(color = palette.glassBorder)

                InfoItemRow(
                    icon = Icons.Default.Code,
                    title = "Open-Source Licenses",
                    subtitle = "AndroidX, Compose, Room, SAF v1.3.4, Eigen, libmysofa & KissFFT",
                    onClick = { activeSheet = InfoSheetType.Licenses },
                    testTag = "info_licenses_row"
                )

                HorizontalDivider(color = palette.glassBorder)

                InfoItemRow(
                    icon = Icons.Default.Description,
                    title = "References & Documentations",
                    subtitle = "Android NDK, AAudio, USB Audio / UAC, SAF Spatial Audio, Room & Compose",
                    onClick = { activeSheet = InfoSheetType.Documentation },
                    testTag = "info_documentation_row"
                )

                HorizontalDivider(color = palette.glassBorder)

                InfoItemRow(
                    icon = Icons.AutoMirrored.Filled.Help,
                    title = "Contact Developer",
                    subtitle = "Direct Support and Bug Reporting",
                    onClick = { activeSheet = InfoSheetType.ContactSupport },
                    testTag = "info_contact_row"
                )
            }
        }
    }

    when (val sheet = activeSheet) {
        InfoSheetType.Glossary -> {
            AudioEngineeringGlossarySheet(onDismiss = { activeSheet = null })
        }
        null -> Unit
        else -> {
            InfoDetailBottomSheet(
                sheetType = sheet,
                onDismiss = { activeSheet = null }
            )
        }
    }
}

@Composable
private fun InfoItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String? = null
) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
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
                tint = palette.electricCyan,
                modifier = Modifier.size(20.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = palette.textTertiary,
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
    val palette = CinencciColors
    val context = LocalContext.current
    val buildMeta = remember(context) { readAppBuildMeta(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (sheetType) {
                        InfoSheetType.About -> "ABOUT CINENCCI"
                        InfoSheetType.Glossary -> "AUDIO ENGINEERING GLOSSARY"
                        InfoSheetType.Privacy -> "PRIVACY POLICY"
                        InfoSheetType.Licenses -> "OPEN-SOURCE LICENSES"
                        InfoSheetType.Documentation -> "REFERENCES & DOCUMENTATION"
                        InfoSheetType.ContactSupport -> "CONTACT DEVELOPER"
                    },
                    color = palette.electricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textSecondary)
                }
            }

            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(vertical = 10.dp))

            when (sheetType) {
                InfoSheetType.Glossary -> Unit
                InfoSheetType.About -> {
                    InfoParagraphTitle("Application Overview")
                    InfoDetailRow("Application", "CINENCCI")
                    InfoDetailRow("Version", buildMeta.versionName)
                    InfoDetailRow("Build", buildMeta.buildNumber)
                    InfoDetailRow("Developer", "Arvin Escobar")
                    InfoDetailRow("Platform", "Android (API ${Build.VERSION.SDK_INT})")
                    InfoDetailRow("Architecture", "MVVM • Kotlin Coroutines • Jetpack Compose")
                    InfoDetailRow("Decode Engine", "ANDE (Direct FLAC/WAV/AIFF/ALAC/DSD • MediaCodec • NEON)")
                    InfoDetailRow("Audio Core", "AAudio MMAP Exclusive & AudioTrack Direct HAL")
                    InfoDetailRow("Cinencci Sound", "ASCA 64-Bit Adaptive Spectral Correction")
                    InfoDetailRow("Spatial Audio", "Native SAF v1.3.4 • Custom SOFA • 3-DOF Gyroscope")
                    InfoDetailRow("USB Audio", "Android 14+ AudioMixerAttributes, libusb UAC & DoP/DSD")
                    InfoDetailRow("Library Engine", "4-Stage MediaStore-First + Filesystem / SAF")

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Description:\nCINENCCI is a premium Android music and Internet radio player engineered for unmodified local playback via the Cinencci Native Decode Engine (ANDE), verified direct HAL, Android 14+ USB DAC bit-perfect mixer routing & UAC descriptor inspection, high-speed 4-stage MediaStore/SAF library scanning, 64-bit parametric DSP with Cinencci Sound (ASCA adaptive spectral correction), native SAF 3D spatial audio with custom SOFA & local gyroscope head tracking, Internet Radio streaming, and zero telemetry.",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 18.sp
                    )
                }

                InfoSheetType.Privacy -> {
                    InfoParagraphTitle("Local Storage, Radio Streaming & Zero Telemetry")
                    Text(
                        text = "1. Hybrid Media Discovery & SAF Folder Access:\nCinencci requests READ_MEDIA_AUDIO (or READ_EXTERNAL_STORAGE on Android 12 and below) to query Android's MediaStore audio index, scan unindexed folders (such as .nomedia directories and removable SD cards), and extract embedded tags and cover art. When using Select Folders or importing custom .sofa / FIR files with the system picker, Cinencci retains read-only persistable Storage Access Framework grants solely for your chosen items. Audio files never leave your device, and cleanup/deduplication only manages database entries—never deleting physical music files.\n\n" +
                               "2. On-Device Database & Downsampled Artwork Cache:\nYour indexed library, incremental MediaStore checkpoints, custom playlists, track bookmarks, and custom DSP presets are stored locally in an app-private Room SQLite database. Library list thumbnails are downsampled (<= 512px) and Now Playing display artwork is cached at <= 1080px inside a local cache directory and trimmed automatically under system memory pressure.\n\n" +
                               "3. USB DAC Hardware & Read-Only UAC Descriptor Inspection:\nWhen an external USB DAC is attached, Cinencci inspects AudioDeviceInfo, AudioMixerAttributes (Android 14+), and read-only UsbManager UAC 1.0/2.0/3.0 descriptors (vendor ID, product ID, sample rates, and PCM/DSD formats) strictly to verify routing and report genuine hardware capabilities on-device.\n\n" +
                               "4. Local-Only Head Tracking Sensor Access:\nWhen Head Tracking is explicitly enabled in Studio DSP Spatial Audio, Cinencci listens to Android's on-device TYPE_ROTATION_VECTOR sensor strictly during active spatial playback to rotate binaural HRIR orientation locally in memory. Zero motion telemetry is recorded or transmitted.\n\n" +
                               "5. Radio Streaming Connections & On-Device Cache:\nWhen you use Internet Radio Streaming, Cinencci connects to public Radio Browser directory servers to fetch station listings and search results, and connects directly to the audio stream URL of the broadcaster you choose to play. Radio station directory caches, Favorites, and Recently Played history are stored strictly on-device in app-private storage.\n\n" +
                               "6. Zero Analytics & Explicit External Links:\nCinencci collects zero usage analytics, advertising IDs, crash telemetry, or user tracking data. No personal library files or listening profiles are uploaded. External documentation, license links, and the developer GitHub profile open in your browser only when you tap them.",
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 19.sp
                    )
                }

                InfoSheetType.Licenses -> {
                    InfoParagraphTitle("Open-Source Dependencies Used in Cinencci")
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
                        subtitle = "Copyright (c) JetBrains s.r.o.\nLicensed under the Apache License, Version 2.0. Powers asynchronous audio playback scheduling, 4-stage media scanning, and reactive UI state flows.",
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
                    ClickableReferenceCard(
                        title = "Spatial Audio Framework (SAF v1.3.4)",
                        badge = "ISC / GPLv3 Notice",
                        subtitle = "Copyright (c) Leo McCormack.\nPowers native C++ binaural HRTF rendering, virtual speaker arrays, Ambisonics spherical harmonic decoding, and room acoustics.",
                        urlLabel = "https://github.com/leomccormack/Spatial_Audio_Framework",
                        onClick = { openExternalUrl(context, "https://github.com/leomccormack/Spatial_Audio_Framework") }
                    )
                    ClickableReferenceCard(
                        title = "Eigen Linear Algebra Library (v3.4.0)",
                        badge = "MPL-2.0",
                        subtitle = "Copyright (c) Eigen contributors.\nLicensed under the Mozilla Public License 2.0 for real-time matrix math and spherical harmonic rotations.",
                        urlLabel = "https://eigen.tuxfamily.org",
                        onClick = { openExternalUrl(context, "https://eigen.tuxfamily.org") }
                    )
                    ClickableReferenceCard(
                        title = "libmysofa (SOFA HRTF Reader)",
                        badge = "BSD-3-Clause",
                        subtitle = "Copyright (c) Symonics GmbH.\nLicensed under the 3-Clause BSD License for AES69 SOFA personalized HRTF loading and KD-tree nearest-neighbor lookup.",
                        urlLabel = "https://github.com/hoene/libmysofa",
                        onClick = { openExternalUrl(context, "https://github.com/hoene/libmysofa") }
                    )
                    ClickableReferenceCard(
                        title = "zlib Compression Library",
                        badge = "zlib License",
                        subtitle = "Copyright (c) Jean-loup Gailly and Mark Adler.\nPermissive zlib license backing HDF5/SOFA chunk decompression.",
                        urlLabel = "https://zlib.net",
                        onClick = { openExternalUrl(context, "https://zlib.net") }
                    )
                    ClickableReferenceCard(
                        title = "KissFFT",
                        badge = "BSD-3-Clause",
                        subtitle = "Copyright (c) Mark Borgerding.\nLicensed under the 3-Clause BSD License for fast native FFT convolution and STFT Spectral Observatory analysis.",
                        urlLabel = "https://github.com/mborgerding/kissfft",
                        onClick = { openExternalUrl(context, "https://github.com/mborgerding/kissfft") }
                    )
                    ClickableReferenceCard(
                        title = "Google Sans Flex Variable Font",
                        badge = "SIL OFL 1.1",
                        subtitle = "Copyright (c) Google LLC.\nLicensed under the SIL Open Font License, Version 1.1. Provides multi-axis variable typography (wght, wdth, slnt, opsz, GRAD, ROND) for the Cinencci Material You experience.",
                        urlLabel = "https://fonts.google.com/specimen/Google+Sans+Flex",
                        onClick = { openExternalUrl(context, "https://fonts.google.com/specimen/Google+Sans+Flex") }
                    )
                }

                InfoSheetType.Documentation -> {
                    InfoParagraphTitle("USB Audio & Bit-Perfect References (Android Developers & AOSP)")
                    ClickableReferenceCard(
                        title = "Improve Audio Playback (USB Bit-Perfect)",
                        badge = "Android Developers",
                        subtitle = "Official Google Android Developer guide for USB DAC audio optimization, AudioMixerAttributes (BIT_PERFECT vs DEFAULT), and AudioTrack mixer routing.",
                        urlLabel = "https://developer.android.com/media/platform/improve-audio-playback",
                        onClick = { openExternalUrl(context, "https://developer.android.com/media/platform/improve-audio-playback") }
                    )
                    ClickableReferenceCard(
                        title = "AudioMixerAttributes API Reference",
                        badge = "Android 14+ (API 34)",
                        subtitle = "Official API reference defining MIXER_BEHAVIOR_BIT_PERFECT, DEFAULT mixer behaviors, and verified USB DAC output AudioFormat matching.",
                        urlLabel = "https://developer.android.com/reference/android/media/AudioMixerAttributes",
                        onClick = { openExternalUrl(context, "https://developer.android.com/reference/android/media/AudioMixerAttributes") }
                    )
                    ClickableReferenceCard(
                        title = "AudioManager (Preferred Mixer & Routing)",
                        badge = "Android SDK",
                        subtitle = "Official APIs for setPreferredMixerAttributes, mixer attribute listeners, and active USB audio device routing verification.",
                        urlLabel = "https://developer.android.com/reference/android/media/AudioManager",
                        onClick = { openExternalUrl(context, "https://developer.android.com/reference/android/media/AudioManager") }
                    )
                    ClickableReferenceCard(
                        title = "AudioDeviceInfo (USB Endpoint Capabilities)",
                        badge = "Android SDK",
                        subtitle = "Official APIs for discovering USB audio peripherals (TYPE_USB_DEVICE / TYPE_USB_HEADSET) and inspecting supported sample rates & PCM encodings.",
                        urlLabel = "https://developer.android.com/reference/android/media/AudioDeviceInfo",
                        onClick = { openExternalUrl(context, "https://developer.android.com/reference/android/media/AudioDeviceInfo") }
                    )
                    ClickableReferenceCard(
                        title = "AOSP Preferred Mixer Attributes (HAL)",
                        badge = "Android Open Source Project",
                        subtitle = "AOSP USB audio HAL specification explaining hardware mixer attribute negotiation, verification, and fallback behavior.",
                        urlLabel = "https://source.android.com/docs/core/audio/preferred-mixer-attr",
                        onClick = { openExternalUrl(context, "https://source.android.com/docs/core/audio/preferred-mixer-attr") }
                    )
                    ClickableReferenceCard(
                        title = "Android USB Host Overview",
                        badge = "Android Connectivity",
                        subtitle = "Platform UsbManager and USB Host API used read-only for VID/PID and external USB DAC descriptor inspection alongside AudioDeviceInfo.",
                        urlLabel = "https://developer.android.com/develop/connectivity/usb/host",
                        onClick = { openExternalUrl(context, "https://developer.android.com/develop/connectivity/usb/host") }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    InfoParagraphTitle("Hybrid Media Storage & Library References")
                    ClickableReferenceCard(
                        title = "MediaStore Shared Audio Storage",
                        badge = "Android Storage",
                        subtitle = "Official MediaStore.Audio.Media API powering Cinencci's cursor-first discovery, version checks, and GENERATION_MODIFIED incremental delta scans.",
                        urlLabel = "https://developer.android.com/training/data-storage/shared/media",
                        onClick = { openExternalUrl(context, "https://developer.android.com/training/data-storage/shared/media") }
                    )
                    ClickableReferenceCard(
                        title = "Storage Access Framework (DocumentsContract)",
                        badge = "Android Storage",
                        subtitle = "Official OpenDocumentTree & DocumentsContract cursor APIs powering fast Select Folders traversal with persistable read grants.",
                        urlLabel = "https://developer.android.com/guide/topics/providers/document-provider",
                        onClick = { openExternalUrl(context, "https://developer.android.com/guide/topics/providers/document-provider") }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    InfoParagraphTitle("Audio Core, Persistence & UI References")
                    ClickableReferenceCard(
                        title = "Android NDK",
                        badge = "Integrated • v28.2.13676358",
                        subtitle = "Native C++17 toolchain compiling ANDE (direct pread() RIFF/RF64 WAV, FLAC, ALAC, DSD, AIFF decoders, ARM64 NEON SIMD PCM kernels via <arm_neon.h>), AAudio MMAP engine, libusb DAC transport, and SAF v1.3.4.",
                        urlLabel = "https://developer.android.com/ndk",
                        onClick = { openExternalUrl(context, "https://developer.android.com/ndk") }
                    )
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
                        subtitle = "Platform PCM audio output API supporting native sample rates, 16/24/32-bit integer & float encodings, and performance modes.",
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
                        subtitle = "Compile-time verified SQLite queries, chunked bulk upserts, and reactive Flow streams for local track, playlist, and bookmark persistence.",
                        urlLabel = "https://developer.android.com/training/data-storage/room",
                        onClick = { openExternalUrl(context, "https://developer.android.com/training/data-storage/room") }
                    )
                    ClickableReferenceCard(
                        title = "Jetpack Compose & Material 3",
                        badge = "UI Toolkit",
                        subtitle = "Declarative UI architecture and Material Design 3 adaptive components powering Cinencci.",
                        urlLabel = "https://developer.android.com/develop/ui/compose",
                        onClick = { openExternalUrl(context, "https://developer.android.com/develop/ui/compose") }
                    )
                    ClickableReferenceCard(
                        title = "Spatial Audio Framework & AES69 SOFA",
                        badge = "C++ Native DSP",
                        subtitle = "Reference documentation for SAF v1.3.4 binaural HRTF, Ambisonics (ACN/SN3D), Eigen 3.4.0, libmysofa, and zlib/KissFFT spatial primitives.",
                        urlLabel = "https://leomccormack.github.io/Spatial_Audio_Framework/",
                        onClick = { openExternalUrl(context, "https://leomccormack.github.io/Spatial_Audio_Framework/") }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    InfoParagraphTitle("Supported Local Media Format References")
                    ClickableReferenceCard(
                        title = "FLAC (.flac) — Free Lossless Audio Codec",
                        badge = "Lossless • Hi-Res PCM",
                        subtitle = "RFC 9639 / Xiph.Org lossless audio codec supporting 16/24/32-bit PCM up to 768 kHz with CRC frame verification, Vorbis Comments, and embedded PICTURE cover art.",
                        urlLabel = "https://xiph.org/flac/documentation.html",
                        onClick = { openExternalUrl(context, "https://xiph.org/flac/documentation.html") }
                    )
                    ClickableReferenceCard(
                        title = "WAV (.wav) — RIFF WAVE Linear PCM",
                        badge = "Uncompressed • Studio Master",
                        subtitle = "Microsoft & IBM RIFF WAVE container storing uncompressed integer (16/24/32-bit) or IEEE float PCM for direct, zero-decode-overhead streaming with RIFF INFO / ID3v2 tags.",
                        urlLabel = "https://www.loc.gov/preservation/digital/formats/fdd/fdd000001.shtml",
                        onClick = { openExternalUrl(context, "https://www.loc.gov/preservation/digital/formats/fdd/fdd000001.shtml") }
                    )
                    ClickableReferenceCard(
                        title = "DSD (.dsf / .dff) — Direct Stream Digital",
                        badge = "1-Bit • Native DSD / DoP / PCM",
                        subtitle = "Sony DSF and Philips DSDIFF high-rate 1-bit delta-sigma containers (DSD64–DSD512) supporting Direct Native DSD, DoP transport over USB DACs, or precision 64-bit multi-stage decimation to linear PCM.",
                        urlLabel = "https://www.dsd-guide.com/",
                        onClick = { openExternalUrl(context, "https://www.dsd-guide.com/") }
                    )
                    ClickableReferenceCard(
                        title = "MP3 (.mp3) — MPEG-1/2 Audio Layer III",
                        badge = "ISO/IEC 11172-3 • Universal",
                        subtitle = "Perceptual CBR/VBR MPEG Layer III decoding via hardware-accelerated Android MediaCodec with ID3v2 metadata, APIC cover art, USLT/SYLT lyrics, and ReplayGain.",
                        urlLabel = "https://id3.org/Developer%20Information",
                        onClick = { openExternalUrl(context, "https://id3.org/Developer%20Information") }
                    )
                    ClickableReferenceCard(
                        title = "AAC (.aac) — Advanced Audio Coding (ADTS)",
                        badge = "ISO/IEC 14496-3 • Lossy",
                        subtitle = "Raw ADTS-framed AAC-LC, HE-AAC, and HE-AAC v2 bitstreams decoded smoothly to high-precision linear PCM for Cinencci Engine routing and Studio DSP processing.",
                        urlLabel = "https://developer.android.com/media/platform/supported-formats",
                        onClick = { openExternalUrl(context, "https://developer.android.com/media/platform/supported-formats") }
                    )
                    ClickableReferenceCard(
                        title = "M4A (.m4a) — MPEG-4 Audio (AAC & ALAC)",
                        badge = "ISO BMFF • AAC / ANDE ALAC",
                        subtitle = "ISO/IEC 14496-12 MP4 container supporting both AAC (MediaCodec) and Apple Lossless ALAC (decoded natively in Cinencci ANDE) with iTunes-style moov/udta/meta tags and cover art.",
                        urlLabel = "https://developer.android.com/media/platform/supported-formats",
                        onClick = { openExternalUrl(context, "https://developer.android.com/media/platform/supported-formats") }
                    )
                    ClickableReferenceCard(
                        title = "ALAC (.alac / .m4a / .caf) — Apple Lossless",
                        badge = "Lossless • Native C++ ANDE",
                        subtitle = "Built-in C++17 ANDE Apple Lossless decoder supporting 16-bit and 24-bit bit-accurate decoding, multi-channel frames, MP4/M4A & CAF containers, and sample-accurate seeking.",
                        urlLabel = "https://github.com/macosforge/alac",
                        onClick = { openExternalUrl(context, "https://github.com/macosforge/alac") }
                    )
                    ClickableReferenceCard(
                        title = "AIFF / AIFC (.aif / .aiff / .aifc) — IFF PCM",
                        badge = "Uncompressed • Studio Master",
                        subtitle = "Apple Audio Interchange File Format decoded natively by ANDE (big-endian 16/24/32-bit PCM, IEEE 754 float, and big/little-endian AIFC 'sowt' PCM) with 80-bit IEEE sample rate precision and ID3v2 artwork/tags.",
                        urlLabel = "https://www.loc.gov/preservation/digital/formats/fdd/fdd000005.shtml",
                        onClick = { openExternalUrl(context, "https://www.loc.gov/preservation/digital/formats/fdd/fdd000005.shtml") }
                    )
                    ClickableReferenceCard(
                        title = "Ogg Vorbis (.ogg) — Vorbis I Audio",
                        badge = "Open Lossy • Xiph.Org",
                        subtitle = "Royalty-free perceptual audio coding encapsulated in Ogg pages, supporting arbitrary sample rates, gapless sample-accurate framing, Vorbis Comments, and METADATA_BLOCK_PICTURE.",
                        urlLabel = "https://xiph.org/vorbis/doc/",
                        onClick = { openExternalUrl(context, "https://xiph.org/vorbis/doc/") }
                    )
                    ClickableReferenceCard(
                        title = "Opus (.opus) — IETF Opus Interactive Codec",
                        badge = "RFC 6716 / 7845 • 48 kHz",
                        subtitle = "IETF standardized hybrid SILK/CELT codec in Ogg Opus containers (RFC 7845), natively outputting 48 kHz master PCM with pre-skip trimming and embedded Vorbis Comment cover art.",
                        urlLabel = "https://opus-codec.org/docs/",
                        onClick = { openExternalUrl(context, "https://opus-codec.org/docs/") }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(12.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.56f else 0.66f
                            )
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Note on Proprietary Containers: Proprietary licensed MQA hardware unfolding is excluded to preserve bit-accurate open PCM and verified DSD/DoP playback.",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                InfoSheetType.ContactSupport -> {
                    InfoParagraphTitle("Direct Support and Bug Reporting")
                    Text(
                        text = "For questions, feedback, feature suggestions, or bug reports, you can contact the developer through GitHub.",
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 19.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(16.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.58f else 0.68f
                            )
                            .padding(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Developer",
                                color = palette.textTertiary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Arvin Escobar",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "https://github.com/arvinfescobar",
                                color = palette.electricCyan,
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
                        colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("contact_developer_github_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = palette.accentOnPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Open Developer GitHub",
                            color = palette.accentOnPrimary,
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
    val palette = CinencciColors
    Text(
        text = title,
        color = palette.textPrimary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = PlusJakartaSans,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun InfoDetailRow(label: String, value: String) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.38f).padding(end = 8.dp)
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.62f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClickableReferenceCard(
    title: String,
    badge: String,
    subtitle: String,
    urlLabel: String,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .cinencciGlassPanel(
                shape = RoundedCornerShape(14.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f
            )
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    color = palette.electricCyan,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Box(
                    modifier = Modifier
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = palette.electricCyan,
                            tintAlpha = 0.12f,
                            borderColor = palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = palette.textSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            Text(
                text = subtitle,
                color = palette.textSecondary,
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
                    color = palette.electricCyan.copy(alpha = 0.85f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open link",
                    tint = palette.electricCyan,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
