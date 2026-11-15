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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: DspPresetEntity): Long

    @Update
    suspend fun updatePreset(preset: DspPresetEntity)

    @Query("DELETE FROM dsp_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deletePreset(id: Long)

    @Query("SELECT COUNT(*) FROM dsp_presets")
    suspend fun getCount(): Int
}
