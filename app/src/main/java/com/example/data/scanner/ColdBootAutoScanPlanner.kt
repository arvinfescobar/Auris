package com.example.data.scanner

import java.io.File
import java.util.Locale

/**
 * Pure planning & filtering logic for Cold-Boot Auto-Scan (Selected Folders Only).
 * Ensures:
 *  - Only Selected Folders (local + SAF) are ever eligible — never a full device scan.
 *  - Internal Storage 'Downloads' folder (/storage/emulated/0/Download, /Downloads, primary:Download, etc.)
 *    and all nested subfolders inside it are strictly excluded.
 *  - External SD card music folders and internal /Music folders remain eligible.
 */
object ColdBootAutoScanPlanner {

    const val AUTO_SCAN_SETTING_LABEL =
        "Auto-Scan Selected Folders on Startup excluding the 'Downloads' folder of the Internal Storage"

    private val INTERNAL_STORAGE_ROOTS = listOf(
        "/storage/emulated/0",
        "/storage/emulated/legacy",
        "/sdcard",
        "/mnt/sdcard",
        "/mnt/user/0/primary"
    )

    data class FilteredScanTargets(
        val localFolders: List<String>,
        val safTreeUris: List<String>
    ) {
        val isEmpty: Boolean
            get() = localFolders.isEmpty() && safTreeUris.isEmpty()
    }

    fun normalizePath(rawPath: String): String {
        val unified = rawPath.trim().replace('\\', '/')
        return if (unified.length > 1) unified.trimEnd('/') else unified
    }

    fun isInternalStorageDownloadsPath(
        path: String,
        extraInternalDownloadRoots: List<String> = emptyList()
    ): Boolean {
        if (path.isBlank()) return false
        val norm = normalizePath(path).lowercase(Locale.ROOT)
        val candidates = LinkedHashSet<String>()
        INTERNAL_STORAGE_ROOTS.forEach { root ->
            val cleanRoot = normalizePath(root).lowercase(Locale.ROOT)
            candidates.add("$cleanRoot/download")
            candidates.add("$cleanRoot/downloads")
        }
        extraInternalDownloadRoots.forEach { extra ->
            val cleanExtra = normalizePath(extra).lowercase(Locale.ROOT)
            if (cleanExtra.isNotBlank()) {
                candidates.add(cleanExtra)
                if (cleanExtra.endsWith("/download")) {
                    candidates.add("${cleanExtra}s")
                } else if (cleanExtra.endsWith("/downloads")) {
                    candidates.add(cleanExtra.removeSuffix("s"))
                }
            }
        }
        return candidates.any { dlRoot ->
            norm == dlRoot || norm.startsWith("$dlRoot/")
        }
    }

    fun isInternalStorageDownloadsSafUri(uriString: String): Boolean {
        if (uriString.isBlank()) return false
        val decoded = decodePercentSafe(uriString).trim().lowercase(Locale.ROOT)
        if (decoded.contains("com.android.providers.downloads.documents")) {
            return true
        }
        // Typical ExternalStorageProvider URIs:
        // content://com.android.externalstorage.documents/tree/primary%3ADownload
        // content://com.android.externalstorage.documents/tree/primary%3ADownloads%2FHiRes
        val docSegments = listOf(
            decoded.substringAfter("/tree/", ""),
            decoded.substringAfter("/document/", ""),
            decoded
        ).filter { it.isNotBlank() }

        return docSegments.any { seg ->
            val trimmed = seg.substringBefore('?').trimEnd('/')
            trimmed == "primary:download" ||
                trimmed == "primary:downloads" ||
                trimmed.startsWith("primary:download/") ||
                trimmed.startsWith("primary:downloads/")
        }
    }

    fun defaultSelectedFoldersExcludingDownloads(
        discoveredStandardFolders: List<String>,
        extraInternalDownloadRoots: List<String> = emptyList()
    ): List<String> {
        return discoveredStandardFolders
            .map { normalizePath(it) }
            .filter { it.isNotBlank() && !isInternalStorageDownloadsPath(it, extraInternalDownloadRoots) }
            .distinct()
    }

    fun filterSelectedTargetsExcludingInternalDownloads(
        selectedLocalFolders: List<String>,
        selectedSafTreeUris: List<String>,
        extraInternalDownloadRoots: List<String> = emptyList()
    ): FilteredScanTargets {
        val cleanLocal = selectedLocalFolders
            .map { normalizePath(it) }
            .filter { it.isNotBlank() && !isInternalStorageDownloadsPath(it, extraInternalDownloadRoots) }
            .distinct()

        val cleanSaf = selectedSafTreeUris
            .map { it.trim() }
            .filter { it.isNotBlank() && !isInternalStorageDownloadsSafUri(it) }
            .distinct()

        return FilteredScanTargets(
            localFolders = cleanLocal,
            safTreeUris = cleanSaf
        )
    }

    fun shouldTriggerColdBootScan(
        toggleEnabled: Boolean,
        hasEvaluatedColdBoot: Boolean,
        targets: FilteredScanTargets
    ): Boolean {
        if (!toggleEnabled) return false
        if (hasEvaluatedColdBoot) return false
        return !targets.isEmpty
    }

    private fun decodePercentSafe(input: String): String {
        var current = input
        repeat(2) {
            val sb = StringBuilder(current.length)
            var i = 0
            while (i < current.length) {
                val ch = current[i]
                if (ch == '%' && i + 2 < current.length) {
                    val hex = current.substring(i + 1, i + 3)
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        sb.append(code.toChar())
                        i += 3
                        continue
                    }
                }
                sb.append(ch)
                i++
            }
            val next = sb.toString()
            if (next == current) return next
            current = next
        }
        return current
    }

    fun discoverStandardScanFolders(extraInternalDownloads: List<String> = emptyList()): List<String> {
        val roots = mutableListOf("/storage/emulated/0")
        try {
            val storageDir = File("/storage")
            if (storageDir.exists() && storageDir.canRead()) {
                storageDir.listFiles()?.forEach { sub ->
                    val path = sub.absolutePath
                    if (path != "/storage/emulated" && path != "/storage/self" && sub.isDirectory && sub.canRead()) {
                        roots.add(path)
                    }
                }
            }
        } catch (_: Exception) {}

        val list = mutableListOf<String>()
        list.add("/storage/emulated/0/Music")
        list.add("/storage/emulated/0/Download")
        list.add("/storage/emulated/0/DSD")
        list.add("/storage/emulated/0/Audio")
        list.add("/storage/emulated/0/Hi-Res")
        extraInternalDownloads.forEach { dl ->
            if (dl.isNotBlank()) list.add(dl)
        }
        roots.distinct().forEach { root ->
            if (root != "/storage/emulated/0") {
                list.add("$root/Music")
                list.add("$root/DSD")
                list.add("$root/Audio")
                list.add("$root/Hi-Res")
                list.add(root)
            }
        }
        return list.map { normalizePath(it) }.distinct().filter {
            try {
                File(it).exists()
            } catch (_: Exception) {
                false
            }
        }
    }
}
