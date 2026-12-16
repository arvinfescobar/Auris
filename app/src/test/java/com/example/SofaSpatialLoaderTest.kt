package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.SpatialConfig
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.spatial.SafSpatialConfig
import com.example.audio.spatial.SafSpatialMode
import com.example.audio.spatial.SofaStatusSnapshot
import com.example.audio.spatial.SpatialPresetStore
import com.example.audio.spatial.SpatialRuntimeState
import com.example.audio.spatial.SpatialTelemetrySnapshot
import com.example.ui.components.dsp.SpatialInspector
import com.example.ui.theme.CinencciTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SofaSpatialLoaderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SpatialPresetStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(SpatialPresetStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(context.filesDir, "spatial_sofa").deleteRecursively()
    }

    @Test
    fun `store supports up to 512MB and preserves existing committed sofa when staged import fails`() {
        assertEquals(512L * 1024L * 1024L, SpatialPresetStore.MAX_SOFA_BYTES)

        val store = SpatialPresetStore(context)
        val validSrc = File(context.cacheDir, "valid_test.sofa").apply {
            writeBytes(ByteArray(256) { if (it < 4) 'C'.code.toByte() else (it and 0x7F).toByte() })
        }
        val firstCommitted = store.importSofaFromUri(Uri.fromFile(validSrc), "KEMAR_Ref.sofa")
        assertNotNull(firstCommitted)
        assertEquals("KEMAR_Ref.sofa", firstCommitted?.displayName)
        assertEquals(256L, firstCommitted?.fileSizeBytes)

        // Stage a truncated invalid file and discard it; committed profile must remain intact
        val tinyInvalid = File(context.cacheDir, "tiny_bad.sofa").apply {
            writeBytes(ByteArray(12))
        }
        val badOutcome = store.stageSofaFromUri(Uri.fromFile(tinyInvalid), "TinyBad.sofa")
        assertNull(badOutcome.metadata)
        assertTrue(badOutcome.errorMessage.isNotBlank())

        val persisted = store.loadSavedSofaMetadata()
        assertNotNull(persisted)
        assertEquals("KEMAR_Ref.sofa", persisted?.displayName)
        assertTrue(File(persisted!!.internalFilePath).exists())

        // Stage another valid file, verify commitStagedSofa promotes atomically
        val secondSrc = File(context.cacheDir, "genelec_8030c_sample.sofa").apply {
            writeBytes(ByteArray(1024) { (it % 97).toByte() })
        }
        val stagedOutcome = store.stageSofaFromUri(Uri.fromFile(secondSrc), "Genelec_8030C.sofa")
        assertNotNull(stagedOutcome.metadata)
        assertTrue(stagedOutcome.metadata!!.internalFilePath.endsWith(".staging"))

        // If discarded before commit, original KEMAR_Ref stays committed
        store.discardStagedSofa(stagedOutcome.metadata)
        assertFalse(File(stagedOutcome.metadata!!.internalFilePath).exists())
        assertEquals("KEMAR_Ref.sofa", store.loadSavedSofaMetadata()?.displayName)

        // When committed, updates active profile
        val staged2 = store.stageSofaFromUri(Uri.fromFile(secondSrc), "Genelec_8030C.sofa").metadata!!
        val committed2 = store.commitStagedSofa(staged2)
        assertNotNull(committed2)
        assertEquals("Genelec_8030C.sofa", store.loadSavedSofaMetadata()?.displayName)

        validSrc.delete()
        tinyInvalid.delete()
        secondSrc.delete()
    }

    @Test
    fun `audioEngine handles invalid sofa uri asynchronously without crashing`() {
        val engine = AudioEngine(context)
        val bogusFile = File(context.cacheDir, "non_sofa_garbage.sofa").apply {
            writeBytes(ByteArray(512) { 0x55 })
        }
        engine.loadCustomSofaUri(Uri.fromFile(bogusFile), "non_sofa_garbage.sofa")

        val deadline = System.currentTimeMillis() + 3000L
        while (engine.spatialRuntimeState.value.isLoadingSofa && System.currentTimeMillis() < deadline) {
            Thread.sleep(25L)
        }

        val state = engine.spatialRuntimeState.value
        assertFalse(state.isLoadingSofa)
        assertFalse(state.sofaStatus.isCustomLoaded)
        assertTrue(state.sofaImportError.isNotBlank())
        bogusFile.delete()
        engine.release()
    }

    @Test
    fun `spatial inspector displays loading bar, directivity badge, and validation notes`() {
        val runtimeStateHolder = mutableStateOf(
            SpatialRuntimeState(isLoadingSofa = true)
        )

        composeTestRule.setContent {
            CinencciTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    SpatialInspector(
                        dspSettings = DspSettings(
                            isMasterDspEnabled = true,
                            spatial = SpatialConfig(
                                safEnabled = true,
                                safConfig = SafSpatialConfig(modeCode = SafSpatialMode.SOFA.code)
                            )
                        ),
                        onUpdateSettings = {},
                        onResetSpatial = {},
                        spatialRuntimeState = runtimeStateHolder.value
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("spatial_sofa_loading_indicator")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("spatial_sofa_load_button")
            .assertIsNotEnabled()

        runtimeStateHolder.value = SpatialRuntimeState(
            isLoadingSofa = false,
            activeSofaName = "Genelec 8030C SourceDirectivity",
            sofaFileSizeBytes = 178L * 1024L * 1024L,
            sofaStatus = SofaStatusSnapshot(
                isCustomLoaded = true,
                isValid = true,
                numMeasurements = 16800,
                numReceivers = 1,
                irLength = 4096,
                sampleRate = 48000,
                title = "Genelec 8030C",
                databaseName = "Genelec SourceDirectivity"
            ),
            telemetry = SpatialTelemetrySnapshot(
                isInitialized = true,
                usingCustomSofa = true,
                hrirDirectionCount = 2048,
                hrirFilterLength = 512,
                validationWarning = "SourceDirectivity (R=1) detected — loudspeaker radiation cascaded with built-in binaural KEMAR."
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Directivity R=1", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("178.0 MB", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("spatial_sofa_validation_note").performScrollTo().assertIsDisplayed()
    }
}
