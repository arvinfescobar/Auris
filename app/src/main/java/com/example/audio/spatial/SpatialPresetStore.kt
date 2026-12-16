package com.example.audio.spatial

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class SofaImportOutcome(
    val metadata: SofaProfileMetadata? = null,
    val errorMessage: String = ""
)

/**
 * Persists user-imported .sofa HRTF/Directivity files inside app-private internal storage
 * so custom SOFA profiles survive app restarts without broad external storage permissions.
 * Uses staged temp copy + atomic promotion after native parser verification so a failed
 * or oversized import never destroys a previously working profile.
 */
class SpatialPresetStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val sofaDir = File(appContext.filesDir, "spatial_sofa")

    fun stageSofaFromUri(uri: Uri, displayName: String?): SofaImportOutcome {
        if (!sofaDir.exists() && !sofaDir.mkdirs()) {
            return SofaImportOutcome(errorMessage = "Unable to create SOFA storage directory")
        }

        val resolvedName = resolveDisplayName(uri, displayName)
        val reportedSize = queryUriSize(uri)
        if (reportedSize > MAX_SOFA_BYTES) {
            val sizeMb = reportedSize / (1024L * 1024L)
            return SofaImportOutcome(errorMessage = "SOFA file (${sizeMb} MB) exceeds the 512 MB import limit")
        }

        val stat = runCatching { StatFs(sofaDir.absolutePath) }.getOrNull()
        val totalBytes = stat?.totalBytes ?: 0L
        val availableBytes = stat?.availableBytes ?: Long.MAX_VALUE
        if (totalBytes > 0L && reportedSize > 0L && availableBytes < reportedSize + MIN_STORAGE_HEADROOM_BYTES) {
            val availMb = availableBytes / (1024L * 1024L)
            val needMb = (reportedSize + MIN_STORAGE_HEADROOM_BYTES) / (1024L * 1024L)
            return SofaImportOutcome(
                errorMessage = "Insufficient internal storage (${availMb} MB free, need ~${needMb} MB)"
            )
        }

        val tmpFile = File(sofaDir, "$ACTIVE_SOFA_FILENAME.staging")
        if (tmpFile.exists()) tmpFile.delete()

        return try {
            var copiedBytes = 0L
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return SofaImportOutcome(errorMessage = "Unable to open selected SOFA file stream")

            input.use { stream ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        copiedBytes += read
                        if (copiedBytes > MAX_SOFA_BYTES) {
                            throw IllegalStateException("SOFA file exceeds the 512 MB import limit")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            if (copiedBytes < 64L) {
                tmpFile.delete()
                return SofaImportOutcome(errorMessage = "Selected SOFA file is empty or truncated")
            }

            SofaImportOutcome(
                metadata = SofaProfileMetadata(
                    displayName = resolvedName,
                    internalFilePath = tmpFile.absolutePath,
                    fileSizeBytes = copiedBytes
                )
            )
        } catch (t: Throwable) {
            tmpFile.delete()
            val msg = t.message?.takeIf { it.isNotBlank() } ?: "Failed copying SOFA file into app storage"
            SofaImportOutcome(errorMessage = msg)
        }
    }

    fun commitStagedSofa(staged: SofaProfileMetadata): SofaProfileMetadata? {
        if (!sofaDir.exists()) sofaDir.mkdirs()
        val src = File(staged.internalFilePath)
        val targetFile = File(sofaDir, ACTIVE_SOFA_FILENAME)
        if (!src.exists()) return null

        if (src.absolutePath != targetFile.absolutePath) {
            if (targetFile.exists()) targetFile.delete()
            if (!src.renameTo(targetFile)) {
                src.copyTo(targetFile, overwrite = true)
                src.delete()
            }
        }
        val committed = staged.copy(
            internalFilePath = targetFile.absolutePath,
            fileSizeBytes = targetFile.length()
        )
        saveMetadata(committed)
        return committed
    }

    fun discardStagedSofa(staged: SofaProfileMetadata?) {
        val path = staged?.internalFilePath ?: return
        val targetFile = File(sofaDir, ACTIVE_SOFA_FILENAME)
        if (path != targetFile.absolutePath) {
            runCatching { File(path).delete() }
        }
    }

    fun importSofaFromUri(uri: Uri, displayName: String?): SofaProfileMetadata? {
        val outcome = stageSofaFromUri(uri, displayName)
        val staged = outcome.metadata ?: return null
        return commitStagedSofa(staged)
    }

    fun loadSavedSofaMetadata(): SofaProfileMetadata? {
        var path = prefs.getString(KEY_SOFA_PATH, null)
        var name = prefs.getString(KEY_SOFA_NAME, "") ?: ""
        if (path == null) {
            val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            path = legacy.getString(KEY_SOFA_PATH, null) ?: return null
            name = legacy.getString(KEY_SOFA_NAME, "") ?: ""
            val legacySize = legacy.getLong(KEY_SOFA_SIZE, 0L)
            prefs.edit()
                .putString(KEY_SOFA_PATH, path)
                .putString(KEY_SOFA_NAME, name)
                .putLong(KEY_SOFA_SIZE, legacySize)
                .apply()
        }
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() < 64L) {
            clearCustomSofa()
            return null
        }
        return SofaProfileMetadata(
            displayName = name.ifBlank { file.name },
            internalFilePath = file.absolutePath,
            fileSizeBytes = file.length()
        )
    }

    fun clearCustomSofa() {
        val targetFile = File(sofaDir, ACTIVE_SOFA_FILENAME)
        if (targetFile.exists()) targetFile.delete()
        val stagingFile = File(sofaDir, "$ACTIVE_SOFA_FILENAME.staging")
        if (stagingFile.exists()) stagingFile.delete()
        prefs.edit()
            .remove(KEY_SOFA_PATH)
            .remove(KEY_SOFA_NAME)
            .remove(KEY_SOFA_SIZE)
            .apply()
    }

    private fun resolveDisplayName(uri: Uri, displayName: String?): String {
        val trimmed = displayName?.trim()?.takeIf { it.isNotBlank() }
        if (trimmed != null) return trimmed
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val queried = c.getString(idx)?.trim()
                        if (!queried.isNullOrBlank()) return queried
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Custom HRTF.sofa"
    }

    private fun queryUriSize(uri: Uri): Long {
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null && f.exists()) return f.length()
        }
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) c.getLong(idx) else -1L
                } else -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun saveMetadata(meta: SofaProfileMetadata) {
        prefs.edit()
            .putString(KEY_SOFA_PATH, meta.internalFilePath)
            .putString(KEY_SOFA_NAME, meta.displayName)
            .putLong(KEY_SOFA_SIZE, meta.fileSizeBytes)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "cinencci_spatial_sofa_prefs"
        private const val LEGACY_PREFS_NAME = "auris_spatial_sofa_prefs"
        const val MAX_SOFA_BYTES = 512L * 1024L * 1024L
        private const val MIN_STORAGE_HEADROOM_BYTES = 32L * 1024L * 1024L
        private const val COPY_BUFFER_BYTES = 128 * 1024
        private const val KEY_SOFA_PATH = "active_sofa_path"
        private const val KEY_SOFA_NAME = "active_sofa_name"
        private const val KEY_SOFA_SIZE = "active_sofa_size"
        private const val ACTIVE_SOFA_FILENAME = "active_hrtf.sofa"
    }
}
