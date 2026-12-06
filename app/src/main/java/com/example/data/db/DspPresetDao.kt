package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.audio.dsp.DspPresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DspPresetDao {

    @Query("SELECT * FROM dsp_presets ORDER BY isBuiltIn DESC, name ASC")
    fun getAllPresets(): Flow<List<DspPresetEntity>>

    @Query("SELECT * FROM dsp_presets ORDER BY isBuiltIn DESC, name ASC")
    suspend fun getAllPresetsOnce(): List<DspPresetEntity>

    @Query("SELECT * FROM dsp_presets WHERE id = :id LIMIT 1")
    suspend fun getPresetById(id: Long): DspPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: DspPresetEntity): Long

    @Update
    suspend fun updatePreset(preset: DspPresetEntity)

    @Query("UPDATE dsp_presets SET name = :newName WHERE id = :id AND isBuiltIn = 0")
    suspend fun renameCustomPreset(id: Long, newName: String)

    @Query("UPDATE dsp_presets SET userNotes = :notes WHERE id = :id")
    suspend fun updatePresetNotes(id: Long, notes: String)

    @Query("DELETE FROM dsp_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deletePreset(id: Long)

    @Query("DELETE FROM dsp_presets WHERE isBuiltIn = 1")
    suspend fun deleteAllBuiltInPresets()

    @Query("SELECT COUNT(*) FROM dsp_presets")
    suspend fun getCount(): Int
}
