package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.art.ArtworkManager
import com.example.data.db.AppDatabase
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.repository.MediaRepository
import com.example.data.scanner.HybridScanProgress
import com.example.data.scanner.ScanStage
import com.example.data.scanner.StageStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HybridScannerTest {

    data class FakeMediaRow(
        val id: Long,
        val displayName: String,
        val title: String,
        val artist: String,
        val album: String,
        val albumId: Long,
        val durationMs: Long,
        val sizeBytes: Long,
        val dateModifiedSec: Long,
        val mimeType: String,
        val trackNumber: Int,
        val dataPath: String,
        val composer: String?,
        val year: String?,
        val relativePath: String,
        val isPending: Int = 0,
        val isTrashed: Int = 0,
        val generationModified: Long = 1L,
        val albumArtist: String? = null,
        val genre: String? = null,
        val discNumber: Int = 1
    )

    class FakeMediaStoreProvider : ContentProvider() {
        val rows = ArrayList<FakeMediaRow>()
        var versionToken: String = "ms_v1"

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = projection ?: arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.COMPOSER,
                MediaStore.Audio.Media.YEAR,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.GENERATION_MODIFIED,
                MediaStore.Audio.AudioColumns.ALBUM_ARTIST,
                MediaStore.Audio.AudioColumns.GENRE,
                MediaStore.Audio.AudioColumns.DISC_NUMBER,
                MediaStore.MediaColumns.IS_TRASHED
            )

            val filtered = when {
                selection != null && selection.contains(MediaStore.MediaColumns.GENERATION_MODIFIED) -> {
                    val threshold = selectionArgs?.firstOrNull()?.toLongOrNull() ?: 0L
                    rows.filter { it.generationModified > threshold }
                }
                selection != null && selection.contains("LIKE") && selectionArgs != null -> {
                    val prefixes = selectionArgs.map { it.removeSuffix("%").lowercase() }
                    rows.filter { r ->
                        val p = r.dataPath.lowercase()
                        prefixes.any { pref -> p.startsWith(pref) }
                    }
                }
                else -> rows
            }

            val cursor = MatrixCursor(cols, filtered.size)
            for (r in filtered) {
                val values = Array<Any?>(cols.size) { idx ->
                    when (cols[idx]) {
                        MediaStore.Audio.Media._ID -> r.id
                        MediaStore.Audio.Media.DISPLAY_NAME -> r.displayName
                        MediaStore.Audio.Media.TITLE -> r.title
                        MediaStore.Audio.Media.ARTIST -> r.artist
                        MediaStore.Audio.Media.ALBUM -> r.album
                        MediaStore.Audio.Media.ALBUM_ID -> r.albumId
                        MediaStore.Audio.Media.DURATION -> r.durationMs
                        MediaStore.Audio.Media.SIZE -> r.sizeBytes
                        MediaStore.Audio.Media.DATE_MODIFIED -> r.dateModifiedSec
                        MediaStore.Audio.Media.MIME_TYPE -> r.mimeType
                        MediaStore.Audio.Media.TRACK -> r.trackNumber
                        MediaStore.Audio.Media.DATA -> r.dataPath
                        MediaStore.Audio.Media.COMPOSER -> r.composer
                        MediaStore.Audio.Media.YEAR -> r.year
                        MediaStore.MediaColumns.RELATIVE_PATH -> r.relativePath
                        MediaStore.MediaColumns.IS_PENDING -> r.isPending
                        MediaStore.MediaColumns.GENERATION_MODIFIED -> r.generationModified
                        MediaStore.Audio.AudioColumns.ALBUM_ARTIST -> r.albumArtist
                        MediaStore.Audio.AudioColumns.GENRE -> r.genre
                        MediaStore.Audio.AudioColumns.DISC_NUMBER -> r.discNumber
                        MediaStore.MediaColumns.IS_TRASHED -> r.isTrashed
                        else -> null
                    }
                }
                cursor.addRow(values)
            }
            return cursor
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method.contains("version", ignoreCase = true)) {
                return Bundle().apply { putString("result", versionToken) }
            }
            return super.call(method, arg, extras)
        }

        override fun getType(uri: Uri): String = "audio/flac"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    class FakeSafProvider : ContentProvider() {
        data class SafDoc(
            val docId: String,
            val name: String,
            val mimeType: String,
            val size: Long,
            val lastModified: Long
        )

        val childrenByParent = HashMap<String, MutableList<SafDoc>>()

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = projection ?: arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            val segs = uri.pathSegments
            val childrenIndex = segs.indexOf("children")
            val parentId = if (childrenIndex > 0) segs[childrenIndex - 1] else segs.lastOrNull() ?: ""
            val docs = childrenByParent[parentId].orEmpty()
            val cursor = MatrixCursor(cols, docs.size)
            for (d in docs) {
                cursor.addRow(Array<Any?>(cols.size) { i ->
                    when (cols[i]) {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID -> d.docId
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME -> d.name
                        DocumentsContract.Document.COLUMN_MIME_TYPE -> d.mimeType
                        DocumentsContract.Document.COLUMN_SIZE -> d.size
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED -> d.lastModified
                        else -> null
                    }
                })
            }
            return cursor
        }

        override fun getType(uri: Uri): String = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    @Test
    fun `test mediastore discovery and chunked indexing benchmarks at 1k 5k and 10k tracks with incremental rescan`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = FakeMediaStoreProvider()
        ShadowContentResolver.registerProviderInternal("media", provider)

        val benchSizes = listOf(1000, 5000, 10000)
        val reportLines = ArrayList<String>()

        for (count in benchSizes) {
            context.getSharedPreferences("cinencci_scanner_checkpoint", Context.MODE_PRIVATE)
                .edit().clear().commit()

            provider.rows.clear()
            val formats = listOf("flac", "opus", "wav", "mp3", "m4a", "ogg")
            val mimes = listOf("audio/flac", "audio/opus", "audio/wav", "audio/mpeg", "audio/mp4", "audio/ogg")
            for (i in 1..count) {
                val fIdx = (i - 1) % formats.size
                val ext = formats[fIdx]
                provider.rows.add(
                    FakeMediaRow(
                        id = i.toLong(),
                        displayName = "Track_$i.$ext",
                        title = "Reference Track $i",
                        artist = "Ensemble ${(i % 50) + 1}",
                        album = "Master Session ${(i % 200) + 1}",
                        albumId = ((i % 200) + 1).toLong(),
                        durationMs = 180_000L + (i % 120) * 1000L,
                        sizeBytes = 25_000_000L + i * 1024L,
                        dateModifiedSec = 1_700_000_000L + i,
                        mimeType = mimes[fIdx],
                        trackNumber = (i % 12) + 1,
                        dataPath = "/storage/emulated/0/Music/Bench_${count}/Album_${(i % 200) + 1}/Track_$i.$ext",
                        composer = if (i % 4 == 0) "Ludwig van Beethoven" else null,
                        year = "2024",
                        relativePath = "Music/Bench_${count}/Album_${(i % 200) + 1}/",
                        generationModified = 100L + (i % 20),
                        genre = if (i % 3 == 0) "Classical" else null
                    )
                )
            }

            val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            try {
                val repo = MediaRepository(
                    context = context,
                    trackDao = db.trackDao(),
                    playlistDao = db.playlistDao(),
                    bookmarkDao = db.trackBookmarkDao()
                )

                val seenStages = ArrayList<ScanStage>()
                val res = repo.discoverAndIndexLibrary(
                    onHybridProgress = { p: HybridScanProgress ->
                        if (seenStages.lastOrNull() != p.activeStage) {
                            seenStages.add(p.activeStage)
                        }
                    }
                )

                assertEquals(count, res.mediaStoreCandidates)
                assertEquals(count, res.newAdded)
                assertEquals(count, db.trackDao().getCount())
                assertTrue(seenStages.contains(ScanStage.DISCOVERY))
                assertTrue(seenStages.contains(ScanStage.INDEXING))

                // Verify Stage B made library rows immediately usable before Stage C/D
                val sampleTrack = db.trackDao().getAllTracksSnapshot().first { it.title == "Reference Track 4" }
                assertEquals("Ludwig van Beethoven", sampleTrack.composer)
                assertNull(sampleTrack.genre) // missing genre must remain null, no fake default

                // Also verify incremental no-change re-scan skips all existing records
                val rescan = repo.discoverAndIndexLibrary()
                assertEquals(0, rescan.newAdded)
                assertEquals(0, rescan.updatedCount)
                assertEquals(0, rescan.ghostFilesPruned)
                assertEquals(count, db.trackDao().getCount())

                reportLines.add(
                    "BENCHMARK [$count tracks] StageA_discovery=${res.discoveryMs}ms StageB_indexing=${res.indexingMs}ms IncrementalRescan=${rescan.discoveryMs + rescan.indexingMs}ms"
                )
            } finally {
                db.close()
            }
        }

        reportLines.forEach { println(it) }
    }

    @Test
    fun `test incremental modification updates track in place without breaking playlists or deleting physical files`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "cinencci_incremental_update_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MediaRepository(
                context = context,
                trackDao = db.trackDao(),
                playlistDao = db.playlistDao(),
                bookmarkDao = db.trackBookmarkDao()
            )
            val file1 = File(tempDir, "sonata_one.flac").apply { writeBytes(ByteArray(256) { 1 }) }
            val file2 = File(tempDir, "sonata_two.opus").apply { writeBytes(ByteArray(256) { 2 }) }
            file1.setLastModified(1_700_000_000_000L)

            val first = repo.scanMediaLibrary(customFolders = listOf(tempDir.absolutePath))
            assertEquals(2, first.newAdded)

            val tracksAfterFirst = db.trackDao().getAllTracksSnapshot()
            val t1 = tracksAfterFirst.first { it.filePath == file1.absolutePath }
            val originalTrackId = t1.id

            // Add Track 1 to a playlist and attach a bookmark
            val playlistId = repo.createPlaylist("Reference Favorites")
            repo.addTrackToPlaylist(playlistId, originalTrackId)
            repo.saveBookmark(originalTrackId, t1.signatureHash, "Intro Cadenza", 12_500L)

            // Modify file1 size & modification timestamp -> triggers incremental update
            file1.writeBytes(ByteArray(1024) { 3 })
            file1.setLastModified(1_700_000_600_000L)

            val second = repo.scanMediaLibrary(customFolders = listOf(tempDir.absolutePath))
            assertEquals(0, second.newAdded)
            assertEquals(1, second.updatedCount)

            val reloadedT1 = db.trackDao().getAllTracksSnapshot().first { it.filePath == file1.absolutePath }
            assertEquals(originalTrackId, reloadedT1.id)
            assertEquals(1024L, reloadedT1.fileSizeBytes)

            // FK cascade did NOT drop playlist membership or bookmark
            val playlistTracks = repo.getTracksForPlaylist(playlistId).first()
            assertEquals(listOf(originalTrackId), playlistTracks.map { it.id })
            val bookmarks = repo.getBookmarksForTrack(reloadedT1.signatureHash).first()
            assertEquals(1, bookmarks.size)
            assertEquals("Intro Cadenza", bookmarks.first().name)

            // Delete file2 externally -> ghost cleanup prunes DB entry for file2 without touching file1 on disk
            assertTrue(file2.delete())
            val third = repo.scanMediaLibrary(customFolders = listOf(tempDir.absolutePath))
            assertEquals(1, third.ghostFilesPruned)
            assertEquals(1, db.trackDao().getCount())
            assertTrue("Physical file1 must never be deleted by scanner", file1.exists())
        } finally {
            tempDir.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun `test hybrid mediastore plus unindexed filesystem merges cleanly without duplicating overlapping files`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("cinencci_scanner_checkpoint", Context.MODE_PRIVATE).edit().clear().commit()

        val rootDir = File(context.cacheDir, "cinencci_hybrid_merge_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val fIndexedFlac = File(rootDir, "indexed_track.flac").apply { writeBytes(ByteArray(128) { 7 }) }
        val fIndexedOpus = File(rootDir, "indexed_opus.opus").apply { writeBytes(ByteArray(128) { 8 }) }
        val fUnindexedOpus = File(rootDir, "unindexed_hidden.opus").apply { writeBytes(ByteArray(128) { 9 }) }
        File(rootDir, ".nomedia").writeText("") // unindexed files inside .nomedia directory
        val fUntaggedA = File(rootDir, "raw_take_01.wav").apply { writeBytes(ByteArray(128) { 10 }) }
        val fUntaggedB = File(rootDir, "raw_take_02.wav").apply { writeBytes(ByteArray(128) { 11 }) }

        val provider = FakeMediaStoreProvider().apply {
            rows.add(
                FakeMediaRow(
                    id = 501L,
                    displayName = fIndexedFlac.name,
                    title = "Indexed Master",
                    artist = "Studio Quintet",
                    album = "Live Tape",
                    albumId = 10L,
                    durationMs = 210_000L,
                    sizeBytes = fIndexedFlac.length(),
                    dateModifiedSec = fIndexedFlac.lastModified() / 1000L,
                    mimeType = "audio/flac",
                    trackNumber = 1,
                    dataPath = fIndexedFlac.absolutePath,
                    composer = "A. Composer",
                    year = "2023",
                    relativePath = ""
                )
            )
            rows.add(
                FakeMediaRow(
                    id = 502L,
                    displayName = fIndexedOpus.name,
                    title = "Indexed Opus",
                    artist = "Opus Trio",
                    album = "Modern Works",
                    albumId = 11L,
                    durationMs = 195_000L,
                    sizeBytes = fIndexedOpus.length(),
                    dateModifiedSec = fIndexedOpus.lastModified() / 1000L,
                    mimeType = "audio/opus",
                    trackNumber = 2,
                    dataPath = fIndexedOpus.absolutePath,
                    composer = null,
                    year = "2024",
                    relativePath = ""
                )
            )
        }
        ShadowContentResolver.registerProviderInternal("media", provider)

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MediaRepository(context, db.trackDao(), db.playlistDao(), db.trackBookmarkDao())
            val res = repo.discoverAndIndexLibrary(customFolders = listOf(rootDir.absolutePath))

            // 2 from MediaStore + 3 unindexed local files (unindexed_hidden.opus + 2 untagged .wav)
            assertEquals(2, res.mediaStoreCandidates)
            assertEquals(3, res.filesystemCandidates)
            assertEquals(5, res.newAdded)
            assertEquals(5, db.trackDao().getCount())

            val storedPaths = db.trackDao().getAllTracksSnapshot().map { it.filePath }.toSet()
            assertTrue(storedPaths.contains(fIndexedFlac.absolutePath))
            assertTrue(storedPaths.contains(fIndexedOpus.absolutePath))
            assertTrue(storedPaths.contains(fUnindexedOpus.absolutePath))
            assertTrue(storedPaths.contains(fUntaggedA.absolutePath))
            assertTrue(storedPaths.contains(fUntaggedB.absolutePath))
        } finally {
            rootDir.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun `test select folders and saf tree discovery respect strict folder boundaries`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = FakeMediaStoreProvider()
        ShadowContentResolver.registerProviderInternal("media", provider)

        val safAuthority = "com.cinencci.test.saf"
        val safProvider = FakeSafProvider().apply {
            childrenByParent["primary:MusicSaf"] = mutableListOf(
                FakeSafProvider.SafDoc(
                    docId = "primary:MusicSaf/SubAlbum",
                    name = "SubAlbum",
                    mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                    size = 0L,
                    lastModified = 1_700_000_000_000L
                ),
                FakeSafProvider.SafDoc(
                    docId = "primary:MusicSaf/saf_symphony.flac",
                    name = "saf_symphony.flac",
                    mimeType = "audio/flac",
                    size = 44_000_000L,
                    lastModified = 1_700_000_000_000L
                )
            )
            childrenByParent["primary:MusicSaf/SubAlbum"] = mutableListOf(
                FakeSafProvider.SafDoc(
                    docId = "primary:MusicSaf/SubAlbum/movement_two.opus",
                    name = "movement_two.opus",
                    mimeType = "audio/opus",
                    size = 12_000_000L,
                    lastModified = 1_700_000_000_000L
                )
            )
        }
        ShadowContentResolver.registerProviderInternal(safAuthority, safProvider)

        val folderA = File(context.cacheDir, "cinencci_sel_folder_a").apply { deleteRecursively(); mkdirs() }
        val folderB = File(context.cacheDir, "cinencci_sel_folder_b").apply { deleteRecursively(); mkdirs() }
        val inA = File(folderA, "selected_a.wav").apply { writeBytes(ByteArray(64) { 1 }) }
        val inB = File(folderB, "excluded_b.flac").apply { writeBytes(ByteArray(64) { 2 }) }

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MediaRepository(context, db.trackDao(), db.playlistDao(), db.trackBookmarkDao())
            val safTreeUri = DocumentsContract.buildTreeDocumentUri(safAuthority, "primary:MusicSaf").toString()

            val result = repo.discoverAndIndexLibrary(
                customFolders = listOf(folderA.absolutePath),
                safTreeUris = listOf(safTreeUri)
            )

            assertEquals(3, result.newAdded) // 1 from folderA + 2 from SAF tree
            val titles = db.trackDao().getAllTracksSnapshot().map { it.title }.toSet()
            assertTrue(titles.contains("selected_a"))
            assertTrue(titles.contains("saf_symphony"))
            assertTrue(titles.contains("movement_two"))
            assertFalse("Folder B outside Select Folders MUST NOT be scanned", titles.contains("excluded_b"))
            assertTrue(inA.exists() && inB.exists())
        } finally {
            folderA.deleteRecursively()
            folderB.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun `test full scan preserves tracks on disconnected removable sd card storage`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = FakeMediaStoreProvider()
        ShadowContentResolver.registerProviderInternal("media", provider)

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val sdTrack = Track(
                uri = "file:///storage/DEAD-BEEF/Music/hires_sd.flac",
                filePath = "/storage/DEAD-BEEF/Music/hires_sd.flac",
                title = "SD Hi-Res Track",
                artist = "SD Artist",
                album = "SD Album",
                durationMs = 240_000L,
                sampleRate = 192000,
                bitDepth = 24,
                bitrateKbps = 4608,
                format = "FLAC",
                fileSizeBytes = 55_000_000L,
                signatureHash = "sd_deadbeef_1"
            )
            db.trackDao().insertTrack(sdTrack)

            val repo = MediaRepository(context, db.trackDao(), db.playlistDao(), db.trackBookmarkDao())
            val res = repo.discoverAndIndexLibrary()

            assertEquals(0, res.ghostFilesPruned)
            assertEquals(1, db.trackDao().getCount())
            assertEquals("SD Hi-Res Track", db.trackDao().getAllTracksSnapshot().first().title)
        } finally {
            db.close()
        }
    }

    @Test
    fun `test room migration 7 to 8 preserves tracks playlists and bookmarks without data loss`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "cinencci_migration_v7_test.db").apply { delete() }

        // Build exact v7 SQLite database on disk
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `tracks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `filePath` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT, `durationMs` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitDepth` INTEGER NOT NULL, `channels` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL, `format` TEXT NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `signatureHash` TEXT NOT NULL, `dynamicRangeScore` INTEGER NOT NULL, `artworkDrawable` TEXT, `artworkUri` TEXT, `isHiRes` INTEGER NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL, `year` TEXT, `genre` TEXT, `lyricsRaw` TEXT, `dateAdded` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tracks_signatureHash` ON `tracks` (`signatureHash`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_isHiRes` ON `tracks` (`isHiRes`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_album` ON `tracks` (`album`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_artist` ON `tracks` (`artist`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `playlist_tracks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `trackId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId` ON `playlist_tracks` (`playlistId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_trackId` ON `playlist_tracks` (`trackId`)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId_trackId` ON `playlist_tracks` (`playlistId`, `trackId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `dsp_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `isBuiltIn` INTEGER NOT NULL, `is64Bit` INTEGER NOT NULL, `peqGainsCsv` TEXT NOT NULL, `peqFreqsCsv` TEXT NOT NULL, `peqQsCsv` TEXT NOT NULL, `convolutionProfile` TEXT NOT NULL, `crossfeedEnabled` INTEGER NOT NULL, `crossfeedLevelDb` REAL NOT NULL, `balanceTrimDb` REAL NOT NULL, `replayGainPreampDb` REAL NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `track_bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackId` INTEGER NOT NULL, `signatureHash` TEXT NOT NULL, `name` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_track_bookmarks_signatureHash` ON `track_bookmarks` (`signatureHash`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_track_bookmarks_trackId` ON `track_bookmarks` (`trackId`)")

        rawDb.execSQL("INSERT INTO tracks (id, uri, filePath, title, artist, album, albumArtist, durationMs, sampleRate, bitDepth, channels, bitrateKbps, format, fileSizeBytes, signatureHash, dynamicRangeScore, artworkDrawable, artworkUri, isHiRes, trackNumber, discNumber, year, genre, lyricsRaw, dateAdded) VALUES (1, 'file:///music/v7.flac', '/music/v7.flac', 'Migrated Concerto', 'Classic Soloist', 'V7 Vinyl', 'Classic Soloist', 310000, 96000, 24, 2, 4608, 'FLAC', 48000000, 'v7_sig_1', 14, NULL, NULL, 1, 1, 1, '1999', NULL, NULL, 1700000000)")
        rawDb.execSQL("INSERT INTO playlists (id, name, createdAt) VALUES (10, 'Legacy Playlist', 1700000000)")
        rawDb.execSQL("INSERT INTO playlist_tracks (id, playlistId, trackId, position, addedAt) VALUES (100, 10, 1, 0, 1700000000)")
        rawDb.execSQL("INSERT INTO track_bookmarks (id, trackId, signatureHash, name, timestampMs, createdAt) VALUES (200, 1, 'v7_sig_1', 'Cadenza Peak', 42000, 1700000000)")
        rawDb.execSQL("INSERT INTO dsp_presets (id, name, category, isBuiltIn, is64Bit, peqGainsCsv, peqFreqsCsv, peqQsCsv, convolutionProfile, crossfeedEnabled, crossfeedLevelDb, balanceTrimDb, replayGainPreampDb) VALUES (7, 'Migrated Custom EQ', 'Custom', 0, 0, '1.0,0.0,0.0', '60,1000,8000', '0.71,1.41,0.71', 'Bypass', 1, -5.0, 0.0, -1.5)")
        rawDb.execSQL("PRAGMA user_version = 7")
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
        try {
            val tracks = migratedDb.trackDao().getAllTracksSnapshot()
            assertEquals(1, tracks.size)
            assertEquals("Migrated Concerto", tracks.first().title)
            assertEquals(Track.METADATA_EXTRACTED, tracks.first().metadataStatus)
            assertEquals(Track.ARTWORK_PROCESSED, tracks.first().artworkStatus)
            assertNull(tracks.first().dynamicRangeScore)
            assertEquals(com.example.data.model.DynamicRangeSource.UNAVAILABLE.name, tracks.first().dynamicRangeSource)
            assertEquals(Track.DR_PENDING, tracks.first().dynamicRangeStatus)
            assertNull(tracks.first().composer)
            assertNull(tracks.first().replayGainTrackDb)
            assertNull(tracks.first().replayGainTrackPeak)

            val playlists = migratedDb.playlistDao().getAllPlaylists().first()
            assertEquals(1, playlists.size)
            assertEquals("Legacy Playlist", playlists.first().name)
            val plTracks = migratedDb.playlistDao().getTracksForPlaylist(10L).first()
            assertEquals(listOf(1L), plTracks.map { it.id })

            val bookmarks = migratedDb.trackBookmarkDao().getBookmarksForTrack("v7_sig_1").first()
            assertEquals(1, bookmarks.size)
            assertEquals("Cadenza Peak", bookmarks.first().name)
            assertNull(bookmarks.first().endTimestampMs)

            val presets = migratedDb.dspPresetDao().getAllPresets().first()
            val customPreset = presets.firstOrNull { it.name == "Migrated Custom EQ" }
            assertNotNull(customPreset)
            assertFalse(customPreset!!.spatialSafEnabled)
            assertEquals(1, customPreset.spatialAmbiOrder)
            assertEquals("", customPreset.spatialSofaName)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `test empty mediastore full scan preserves existing non-demo indexed tracks`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyProvider = FakeMediaStoreProvider()
        ShadowContentResolver.registerProviderInternal("media", emptyProvider)

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val existing = Track(
                uri = "content://media/external/audio/media/901",
                filePath = "/storage/emulated/0/Music/Master/nocturne.flac",
                title = "Nocturne in E-Flat",
                artist = "Studio Pianist",
                album = "Midnight Sessions",
                durationMs = 260_000L,
                sampleRate = 96000,
                bitDepth = 24,
                bitrateKbps = 3100,
                format = "FLAC",
                fileSizeBytes = 42_000_000L,
                signatureHash = "existing_901"
            )
            db.trackDao().insertTrack(existing)

            val repo = MediaRepository(context, db.trackDao(), db.playlistDao(), db.trackBookmarkDao())
            val res = repo.discoverAndIndexLibrary()

            assertEquals(0, res.ghostFilesPruned)
            assertEquals(1, db.trackDao().getCount())
            assertEquals("Nocturne in E-Flat", db.trackDao().getAllTracksSnapshot().first().title)
        } finally {
            db.close()
        }
    }

    @Test
    fun `test artwork thumbnail generator downsamples high-res artwork to 512px and reuses per album`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bigBmp = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bigBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bigBmp.recycle()
        val rawBytes = out.toByteArray()

        val key = "test_album_reusable_key"
        val thumbPath = ArtworkManager.persistThumbnailArtwork(context, key, rawBytes, maxDimension = 512)
        assertNotNull(thumbPath)
        val thumbFile = File(thumbPath!!)
        assertTrue(thumbFile.exists())

        val decoded = BitmapFactory.decodeFile(thumbPath)
        assertNotNull(decoded)
        assertTrue("Expected thumbnail width <= 512, was ${decoded.width}", decoded.width <= 512)
        assertTrue("Expected thumbnail height <= 512, was ${decoded.height}", decoded.height <= 512)
        decoded.recycle()

        val reused = ArtworkManager.findReusableAlbumThumbnail(context, key)
        assertEquals(thumbPath, reused)
        thumbFile.delete()
    }

    @Test
    fun `test dsf and dff discovery via local scan, MediaStore Files, and direct document import`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("cinencci_scanner_checkpoint", Context.MODE_PRIVATE).edit().clear().commit()

        val dsdDir = File(context.cacheDir, "cinencci_dsd_scan_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val dsfFile = File(dsdDir, "studio_master.dsf").apply { writeBytes(ByteArray(256) { 0x44 }) }
        val dffFile = File(dsdDir, "dsdiff_sacd.dff").apply { writeBytes(ByteArray(256) { 0x46 }) }

        val provider = FakeMediaStoreProvider().apply {
            rows.add(
                FakeMediaRow(
                    id = 8801L,
                    displayName = "ms_files_master.dsf",
                    title = "ms_files_master",
                    artist = "DSD Ensemble",
                    album = "SACD Vault",
                    albumId = 0L,
                    durationMs = 0L,
                    sizeBytes = 140_000_000L,
                    dateModifiedSec = 1_700_000_000L,
                    mimeType = "application/octet-stream",
                    trackNumber = 1,
                    dataPath = "/storage/emulated/0/DSD/ms_files_master.dsf",
                    composer = null,
                    year = null,
                    relativePath = "DSD/"
                )
            )
        }
        ShadowContentResolver.registerProviderInternal("media", provider)

        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MediaRepository(context, db.trackDao(), db.playlistDao(), db.trackBookmarkDao())

            // 1. Scoped local folder scan picks up both .dsf and .dff as Hi-Res DSD64
            val localRes = repo.discoverAndIndexLibrary(customFolders = listOf(dsdDir.absolutePath))
            assertEquals(2, localRes.newAdded)

            // 2. Full MediaStore scan discovers .dsf even when indexed as application/octet-stream
            val fullRes = repo.discoverAndIndexLibrary()
            assertTrue(fullRes.mediaStoreCandidates >= 1)

            // 3. Direct SAF document URI import accepts picked .dsf file URI cleanly
            val safAuthority = "com.cinencci.dsd.doc"
            val docId = "primary:DSD/picked_single.dff"
            val safProvider = FakeSafProvider().apply {
                childrenByParent[docId] = mutableListOf(
                    FakeSafProvider.SafDoc(
                        docId = docId,
                        name = "picked_single.dff",
                        mimeType = "application/octet-stream",
                        size = 95_000_000L,
                        lastModified = 1_700_000_500_000L
                    )
                )
            }
            ShadowContentResolver.registerProviderInternal(safAuthority, safProvider)
            val pickedUri = DocumentsContract.buildDocumentUri(safAuthority, docId).toString()
            val importRes = repo.importDocumentUris(listOf(pickedUri))
            assertEquals(1, importRes.newAdded)

            val allTracks = db.trackDao().getAllTracksSnapshot()
            val dsfTrack = allTracks.first { it.filePath == dsfFile.absolutePath }
            val dffTrack = allTracks.first { it.filePath == dffFile.absolutePath }
            assertEquals("DSD (DSF)", dsfTrack.format)
            assertEquals("DSD (DFF)", dffTrack.format)
            assertTrue(dsfTrack.isHiRes && dffTrack.isHiRes)
            assertEquals(2_822_400, dsfTrack.sampleRate)
            assertTrue(allTracks.any { it.filePath == "/storage/emulated/0/DSD/ms_files_master.dsf" && it.format == "DSD (DSF)" })
            assertTrue(allTracks.any { it.uri == pickedUri && it.format == "DSD (DFF)" && it.isHiRes })
        } finally {
            dsdDir.deleteRecursively()
            db.close()
        }
    }
}
