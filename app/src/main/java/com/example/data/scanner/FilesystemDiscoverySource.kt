package com.example.data.scanner

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.ArrayDeque

/**
 * Complementary filesystem & Storage Access Framework (SAF) discovery engine.
 * - During Full Storage scans: sweeps only unindexed / missing files on internal storage and SD cards,
 *   skipping paths already returned by MediaStore to avoid redundant I/O.
 * - During Select Folders scans: strictly stays inside user-selected local directories or SAF tree URIs.
 * - Zero MediaMetadataRetriever or audio file reads during Stage A discovery.
 */
class FilesystemDiscoverySource(private val context: Context) {

    suspend fun discoverComplementaryUnindexed(
        alreadyCoveredNormalizedPaths: Set<String>,
        onDiscoveredProgress: ((addedCount: Int, fileName: String) -> Unit)? = null
    ): List<DiscoveredAudioCandidate> {
        val scanDirs = buildFullFallbackDirectories()
        return walkDirectoriesIterative(
            roots = scanDirs,
            alreadyCoveredNormalizedPaths = alreadyCoveredNormalizedPaths,
            maxDepth = 10,
            onDiscoveredProgress = onDiscoveredProgress
        )
    }

    suspend fun discoverSelectedLocations(
        localFolderPaths: List<String>,
        safTreeUris: List<String> = emptyList(),
        alreadyCoveredNormalizedPaths: Set<String> = emptySet(),
        onDiscoveredProgress: ((addedCount: Int, fileName: String) -> Unit)? = null
    ): List<DiscoveredAudioCandidate> {
        val results = ArrayList<DiscoveredAudioCandidate>()
        val seenLocal = HashSet<String>(alreadyCoveredNormalizedPaths)

        val validDirs = localFolderPaths
            .map { File(it) }
            .filter { it.exists() && it.isDirectory && it.canRead() }
        if (validDirs.isNotEmpty()) {
            val fsFound = walkDirectoriesIterative(
                roots = validDirs,
                alreadyCoveredNormalizedPaths = seenLocal,
                maxDepth = 12,
                onDiscoveredProgress = { count, name ->
                    onDiscoveredProgress?.invoke(count, name)
                }
            )
            results.addAll(fsFound)
        }

        for (treeUriStr in safTreeUris) {
            currentCoroutineContext().ensureActive()
            val safFound = walkSafTree(
                treeUriStr = treeUriStr,
                alreadyCoveredPaths = seenLocal,
                maxDepth = 10,
                onDiscoveredProgress = { _, name ->
                    onDiscoveredProgress?.invoke(results.size + 1, name)
                }
            )
            results.addAll(safFound)
        }

        return results
    }

    private fun buildFullFallbackDirectories(): List<File> {
        val candidates = linkedMapOf<String, File>()
        fun addIfValid(dir: File?) {
            if (dir != null && dir.exists() && dir.isDirectory && dir.canRead()) {
                val canon = ScanPathNormalizer.canonicalizeDirectoryCached(dir)
                candidates.putIfAbsent(canon, dir)
            }
        }

        addIfValid(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC))
        addIfValid(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
        addIfValid(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
        addIfValid(File("/storage/emulated/0/Music"))
        addIfValid(File("/storage/emulated/0/Download"))
        addIfValid(File("/storage/emulated/0/Audio"))
        addIfValid(File("/storage/emulated/0/Hi-Res"))
        addIfValid(File("/storage/emulated/0/DSD"))
        addIfValid(File("/storage/emulated/0/Documents"))
        addIfValid(File("/storage/emulated/0/Recordings"))

        // Also sweep readable top-level user directories on internal storage (skipping OS/non-audio system dirs)
        val internalRoot = File("/storage/emulated/0")
        val skippedTopDirs = setOf(
            "android", "dcim", "pictures", "movies", "alarms", "notifications", "ringtones", "lost.dir"
        )
        try {
            internalRoot.listFiles()?.forEach { child ->
                val nameLower = child.name.lowercase()
                if (child.isDirectory && !nameLower.startsWith(".") && nameLower !in skippedTopDirs) {
                    addIfValid(child)
                }
            }
        } catch (_: Throwable) {}

        for (root in ScanPathNormalizer.discoverMountedStorageRoots(context)) {
            if (ScanPathNormalizer.canonicalizeDirectoryCached(root) == "/storage/emulated/0") continue
            addIfValid(File(root, "Music"))
            addIfValid(File(root, "Download"))
            addIfValid(File(root, "Audio"))
            addIfValid(File(root, "Hi-Res"))
            addIfValid(File(root, "DSD"))
            addIfValid(File(root, "Documents"))
            // Only fall back to root scan on removable SD cards (depth-bounded, skips Android system folder)
            addIfValid(root)
        }

        return candidates.values.toList()
    }

    private suspend fun walkDirectoriesIterative(
        roots: List<File>,
        alreadyCoveredNormalizedPaths: Set<String>,
        maxDepth: Int,
        onDiscoveredProgress: ((addedCount: Int, fileName: String) -> Unit)?
    ): List<DiscoveredAudioCandidate> {
        val candidates = ArrayList<DiscoveredAudioCandidate>(128)
        val visitedDirs = HashSet<String>(64)
        val queue = ArrayDeque<Pair<File, Int>>()

        for (root in roots) {
            queue.addLast(root to 0)
        }

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (dir, depth) = queue.removeFirst()
            if (depth > maxDepth || !dir.isDirectory || !dir.canRead()) continue

            val dirCanon = ScanPathNormalizer.canonicalizeDirectoryCached(dir)
            if (!visitedDirs.add(dirCanon)) continue

            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } catch (_: Throwable) {
                null
            } ?: continue

            for (child in children) {
                val name = child.name
                if (child.isDirectory) {
                    if (name.startsWith(".") || name.equals("Android", ignoreCase = true) && depth <= 1) {
                        continue
                    }
                    queue.addLast(child to (depth + 1))
                } else if (child.isFile) {
                    if (!ScanPathNormalizer.isSupportedAudioCandidate(name, mimeType = null)) continue

                    val normPath = ScanPathNormalizer.normalizePathFast(child.absolutePath)
                    if (alreadyCoveredNormalizedPaths.contains(normPath)) continue

                    val sizeBytes = child.length().coerceAtLeast(0L)
                    val lastModMs = child.lastModified().coerceAtLeast(0L)
                    val fileUri = Uri.fromFile(child).toString()
                    val sigHash = ScanPathNormalizer.buildCandidateSignatureHash(
                        normalizedPath = normPath,
                        mediaStoreId = null,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = lastModMs
                    )

                    val fallbackTitle = child.nameWithoutExtension.ifBlank { name }
                    val parentName = child.parentFile?.name?.takeIf { it.isNotBlank() }

                    candidates.add(
                        DiscoveredAudioCandidate(
                            uri = fileUri,
                            filePath = child.absolutePath,
                            displayName = name,
                            mediaStoreId = null,
                            albumId = null,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastModMs,
                            generationModified = null,
                            mimeType = null,
                            title = fallbackTitle,
                            artist = parentName ?: "Unknown Artist",
                            album = parentName ?: "Unknown Album",
                            albumArtist = null,
                            composer = null,
                            genre = null,
                            trackNumber = 1,
                            discNumber = 1,
                            year = null,
                            durationMs = 0L,
                            isFromMediaStore = false,
                            normalizedPath = normPath,
                            signatureHash = sigHash
                        )
                    )

                    if (onDiscoveredProgress != null && (candidates.size % 50 == 0 || candidates.size == 1)) {
                        onDiscoveredProgress(candidates.size, name)
                    }
                }
            }
        }
        return candidates
    }

    fun buildCandidatesFromDocumentUris(documentUris: List<String>): List<DiscoveredAudioCandidate> {
        if (documentUris.isEmpty()) return emptyList()
        val resolver = context.contentResolver
        val result = ArrayList<DiscoveredAudioCandidate>(documentUris.size)
        val seen = HashSet<String>(documentUris.size)
        for (raw in documentUris) {
            val parsed = try { Uri.parse(raw) } catch (_: Exception) { continue }
            var displayName = raw.substringAfterLast('/').substringAfterLast(':').substringAfterLast("%2F")
            var sizeBytes = 0L
            var lastModMs = 0L
            var mime: String? = try { resolver.getType(parsed) } catch (_: Exception) { null }
            try {
                resolver.query(parsed, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        val sizeIdx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (sizeIdx >= 0) sizeBytes = c.getLong(sizeIdx).coerceAtLeast(0L)
                        val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        if (modIdx >= 0) lastModMs = c.getLong(modIdx).coerceAtLeast(0L)
                        val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        if (mimeIdx >= 0) mime = c.getString(mimeIdx) ?: mime
                    }
                }
            } catch (_: Exception) {}
            if (!ScanPathNormalizer.isSupportedAudioCandidate(displayName, mime)) continue

            val docId = try {
                if (DocumentsContract.isDocumentUri(context, parsed)) DocumentsContract.getDocumentId(parsed) else null
            } catch (_: Exception) { null }
            val derivedPath = docId?.let { extractLocalPathFromSafDocId(it) }
            val normPath = derivedPath?.let { ScanPathNormalizer.normalizePathFast(it) }.orEmpty()
            if (!seen.add(raw.lowercase())) continue
            if (normPath.isNotEmpty() && !seen.add(normPath)) continue

            val sigHash = ScanPathNormalizer.buildCandidateSignatureHash(
                normalizedPath = normPath.ifBlank { raw.lowercase() },
                mediaStoreId = null,
                sizeBytes = sizeBytes,
                lastModifiedMs = lastModMs
            )
            result.add(
                DiscoveredAudioCandidate(
                    uri = raw,
                    filePath = derivedPath ?: raw,
                    displayName = displayName,
                    mediaStoreId = null,
                    albumId = null,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = lastModMs,
                    generationModified = null,
                    mimeType = mime,
                    title = displayName.substringBeforeLast('.').ifBlank { displayName },
                    artist = "Unknown Artist",
                    album = "Unknown Album",
                    albumArtist = null,
                    composer = null,
                    genre = null,
                    trackNumber = 1,
                    discNumber = 1,
                    year = null,
                    durationMs = 0L,
                    isFromMediaStore = false,
                    normalizedPath = normPath,
                    signatureHash = sigHash
                )
            )
        }
        return result
    }

    /**
     * Queries a Storage Access Framework (SAF) tree URI strictly within user-granted folders
     * using DocumentsContract cursors (avoids slow DocumentFile per-item IPC overhead).
     */
    private suspend fun walkSafTree(
        treeUriStr: String,
        alreadyCoveredPaths: MutableSet<String>,
        maxDepth: Int,
        onDiscoveredProgress: ((count: Int, name: String) -> Unit)?
    ): List<DiscoveredAudioCandidate> {
        val candidates = ArrayList<DiscoveredAudioCandidate>()
        val treeUri = try {
            Uri.parse(treeUriStr)
        } catch (_: Exception) {
            return candidates
        }
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return candidates
        }

        val resolver = context.contentResolver
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.addLast(rootDocId to 0)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (docId, depth) = queue.removeFirst()
            if (depth > maxDepth) continue

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            try {
                resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (c.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val childDocId = if (idIdx >= 0) c.getString(idIdx) ?: continue else continue
                        val displayName = if (nameIdx >= 0) c.getString(nameIdx) ?: "Audio" else "Audio"
                        val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (!displayName.startsWith(".")) {
                                queue.addLast(childDocId to (depth + 1))
                            }
                            continue
                        }

                        if (!ScanPathNormalizer.isSupportedAudioCandidate(displayName, mime)) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId).toString()
                        val derivedLocalPath = extractLocalPathFromSafDocId(childDocId)
                        val normKey = if (derivedLocalPath != null) {
                            ScanPathNormalizer.normalizePathFast(derivedLocalPath)
                        } else {
                            docUri.lowercase()
                        }
                        if (!alreadyCoveredPaths.add(normKey)) continue

                        val sizeBytes = if (sizeIdx >= 0) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        val lastMod = if (modIdx >= 0) c.getLong(modIdx).coerceAtLeast(0L) else 0L
                        val sigHash = ScanPathNormalizer.buildCandidateSignatureHash(
                            normalizedPath = normKey,
                            mediaStoreId = null,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastMod
                        )

                        candidates.add(
                            DiscoveredAudioCandidate(
                                uri = docUri,
                                filePath = derivedLocalPath ?: docUri,
                                displayName = displayName,
                                mediaStoreId = null,
                                albumId = null,
                                sizeBytes = sizeBytes,
                                lastModifiedMs = lastMod,
                                generationModified = null,
                                mimeType = mime,
                                title = displayName.substringBeforeLast('.').ifBlank { displayName },
                                artist = "Unknown Artist",
                                album = "Unknown Album",
                                albumArtist = null,
                                composer = null,
                                genre = null,
                                trackNumber = 1,
                                discNumber = 1,
                                year = null,
                                durationMs = 0L,
                                isFromMediaStore = false,
                                normalizedPath = normKey,
                                signatureHash = sigHash
                            )
                        )
                        if (onDiscoveredProgress != null && (candidates.size % 40 == 0 || candidates.size == 1)) {
                            onDiscoveredProgress(candidates.size, displayName)
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "SAF tree walk skipped for $docId: ${t.message}")
            }
        }
        return candidates
    }

    private fun extractLocalPathFromSafDocId(docId: String): String? {
        val colon = docId.indexOf(':')
        if (colon <= 0) return null
        val volume = docId.substring(0, colon)
        val rel = docId.substring(colon + 1)
        val candidate = if (volume.equals("primary", ignoreCase = true)) {
            "/storage/emulated/0/$rel"
        } else {
            "/storage/$volume/$rel"
        }
        return if (File(candidate).exists()) candidate else null
    }

    companion object {
        private const val TAG = "FilesystemDiscovery"
    }
}
