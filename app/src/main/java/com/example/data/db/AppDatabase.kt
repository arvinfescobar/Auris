package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.audio.dsp.DspPresetEntity
import com.example.data.dao.TrackBookmarkDao
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrack
import com.example.data.model.Track
import com.example.data.model.TrackBookmark

@Database(
    entities = [Track::class, Playlist::class, PlaylistTrack::class, DspPresetEntity::class, TrackBookmark::class],
    version = 13,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun dspPresetDao(): DspPresetDao
    abstract fun trackBookmarkDao(): TrackBookmarkDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN composer TEXT")
                db.execSQL("ALTER TABLE tracks ADD COLUMN mediaStoreId INTEGER")
                db.execSQL("ALTER TABLE tracks ADD COLUMN lastModifiedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN metadataStatus INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE tracks ADD COLUMN artworkStatus INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_uri ON tracks(uri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_filePath ON tracks(filePath)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_mediaStoreId ON tracks(mediaStoreId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_metadataStatus ON tracks(metadataStatus)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_artworkStatus ON tracks(artworkStatus)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN peqTypesCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN peqSlopesCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN peqEnabledCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN convolutionWetDry REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN crossfeedCutoffHz INTEGER NOT NULL DEFAULT 700")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN replayGainEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN replayGainPreventClipping INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsThresholdDb REAL NOT NULL DEFAULT -18.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsRatio REAL NOT NULL DEFAULT 2.2")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsAttackMs REAL NOT NULL DEFAULT 12.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsReleaseMs REAL NOT NULL DEFAULT 140.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsMakeupDb REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsLimiterEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN dynamicsLimiterCeilingDb REAL NOT NULL DEFAULT -0.3")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialWidth REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialMidSideDb REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialMonoFold INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialInvertRight INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN harmonicEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN harmonicDrive REAL NOT NULL DEFAULT 0.25")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN harmonicEvenBias REAL NOT NULL DEFAULT 0.65")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN harmonicWetDry REAL NOT NULL DEFAULT 0.45")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN userNotes TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSafEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSafMode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialVirtualLayout INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSpeakerAngleDeg REAL NOT NULL DEFAULT 30.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSpeakerSeparation REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSurroundLayout INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialAmbiOrder INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialAmbiChannelOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialAmbiNorm INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialAzimuthDeg REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialElevationDeg REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialDistanceMeters REAL NOT NULL DEFAULT 1.5")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialRoomEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialRoomSize REAL NOT NULL DEFAULT 0.45")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialRoomAbsorption REAL NOT NULL DEFAULT 0.40")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialRoomReverbTimeSec REAL NOT NULL DEFAULT 0.65")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialRoomWetDry REAL NOT NULL DEFAULT 0.25")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialHrtfInterp INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialHeadTracking INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dsp_presets ADD COLUMN spatialSofaName TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE track_bookmarks ADD COLUMN endTimestampMs INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN replayGainTrackDb REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE tracks ADD COLUMN replayGainTrackPeak REAL DEFAULT NULL")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tracks_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumArtist` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `sampleRate` INTEGER NOT NULL,
                        `bitDepth` INTEGER NOT NULL,
                        `channels` INTEGER NOT NULL,
                        `bitrateKbps` INTEGER NOT NULL,
                        `format` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `signatureHash` TEXT NOT NULL,
                        `dynamicRangeScore` INTEGER,
                        `dynamicRangeSource` TEXT NOT NULL DEFAULT 'UNAVAILABLE',
                        `dynamicRangeStatus` INTEGER NOT NULL DEFAULT 0,
                        `artworkDrawable` TEXT,
                        `artworkUri` TEXT,
                        `isHiRes` INTEGER NOT NULL,
                        `trackNumber` INTEGER NOT NULL,
                        `discNumber` INTEGER NOT NULL,
                        `year` TEXT,
                        `genre` TEXT,
                        `lyricsRaw` TEXT,
                        `dateAdded` INTEGER NOT NULL,
                        `composer` TEXT,
                        `mediaStoreId` INTEGER,
                        `lastModifiedMs` INTEGER NOT NULL DEFAULT 0,
                        `metadataStatus` INTEGER NOT NULL DEFAULT 1,
                        `artworkStatus` INTEGER NOT NULL DEFAULT 1,
                        `replayGainTrackDb` REAL DEFAULT NULL,
                        `replayGainTrackPeak` REAL DEFAULT NULL
                    )
                    """.trimIndent()
                )
                // Clear legacy fabricated dynamicRangeScore defaults so tracks are honestly re-evaluated.
                db.execSQL(
                    """
                    INSERT INTO `tracks_new` (
                        `id`, `uri`, `filePath`, `title`, `artist`, `album`, `albumArtist`, `durationMs`,
                        `sampleRate`, `bitDepth`, `channels`, `bitrateKbps`, `format`, `fileSizeBytes`,
                        `signatureHash`, `dynamicRangeScore`, `dynamicRangeSource`, `dynamicRangeStatus`,
                        `artworkDrawable`, `artworkUri`, `isHiRes`, `trackNumber`, `discNumber`, `year`,
                        `genre`, `lyricsRaw`, `dateAdded`, `composer`, `mediaStoreId`, `lastModifiedMs`,
                        `metadataStatus`, `artworkStatus`, `replayGainTrackDb`, `replayGainTrackPeak`
                    )
                    SELECT
                        `id`, `uri`, `filePath`, `title`, `artist`, `album`, `albumArtist`, `durationMs`,
                        `sampleRate`, `bitDepth`, `channels`, `bitrateKbps`, `format`, `fileSizeBytes`,
                        `signatureHash`, NULL, 'UNAVAILABLE', 0,
                        `artworkDrawable`, `artworkUri`, `isHiRes`, `trackNumber`, `discNumber`, `year`,
                        `genre`, `lyricsRaw`, `dateAdded`, `composer`, `mediaStoreId`, `lastModifiedMs`,
                        `metadataStatus`, `artworkStatus`, `replayGainTrackDb`, `replayGainTrackPeak`
                    FROM `tracks`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `tracks`")
                db.execSQL("ALTER TABLE `tracks_new` RENAME TO `tracks`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tracks_signatureHash` ON `tracks` (`signatureHash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_uri` ON `tracks` (`uri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_filePath` ON `tracks` (`filePath`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_mediaStoreId` ON `tracks` (`mediaStoreId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_metadataStatus` ON `tracks` (`metadataStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_artworkStatus` ON `tracks` (`artworkStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_isHiRes` ON `tracks` (`isHiRes`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_album` ON `tracks` (`album`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_artist` ON `tracks` (`artist`)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "resona_audiophile.db"
                ).addMigrations(
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13
                )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
