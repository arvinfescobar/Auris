package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.BiquadFilter
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.LoadedImpulseResponse
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.audio.dsp.ReplayGainConfig
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.stems.StemSettings
import com.example.data.art.ArtworkManager
import com.example.data.db.AppDatabase
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.example.ui.screens.AcousticsScreen
import com.example.ui.theme.CinencciTheme
import com.example.ui.theme.DarkCinencciPalette
import com.example.ui.theme.LightCinencciPalette
import com.example.ui.widget.CinencciMusicWidgetProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DspExpansionAndWidgetArtworkTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("cinencci_widget_state_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        CinencciMusicWidgetProvider.resetInMemoryStateForTest()
        ArtworkManager.clearMemoryCache()
        com.example.audio.service.AudioEngineHolder.instance = null
    }

    @After
    fun tearDown() {
        CinencciMusicWidgetProvider.resetInMemoryStateForTest()
        ArtworkManager.clearMemoryCache()
        com.example.audio.service.AudioEngineHolder.instance = null
    }

    @Test
    fun `version bumped to 1_13_0 with versionCode 14`() {
        assertEquals(14, BuildConfig.VERSION_CODE)
        assertEquals("1.13.0", BuildConfig.VERSION_NAME)
    }

    @Test
    fun `studio room ir generates natural direct sound, early reflections, decorrelated late tail, and invariant drr across sample rates`() {
        val sampleRates = listOf(44100, 48000, 96000, 192000)
        val drrRatios = mutableListOf<Double>()

        for (sr in sampleRates) {
            val tapBudget = if (sr >= 96000) 131072 else 65536
            val ir = FirImpulseEngine.createBuiltInImpulse("Studio Room IR", sr, tapBudget)
            assertEquals("Studio Room IR", ir.profileName)
            assertEquals(2, ir.channels)
            assertTrue(ir.leftTaps.all { it.isFinite() })
            assertTrue(ir.rightTaps.all { it.isFinite() })

            // Tap 0 direct impulse must be dominant coherent transient
            assertTrue("Expected direct sound at tap 0 > 0.7 at $sr Hz", ir.leftTaps[0] > 0.7 && ir.rightTaps[0] > 0.7)

            // Early reflections window (1 ms .. 40 ms)
            val erStart = (sr * 0.001).toInt()
            val erEnd = minOf(ir.tapCount - 1, (sr * 0.040).toInt())
            var erEnergy = 0.0
            for (i in erStart..erEnd) {
                erEnergy += ir.leftTaps[i] * ir.leftTaps[i]
            }
            assertTrue("Expected early reflection energy > 0 at $sr Hz", erEnergy > 0.001)

            // Late reverb tail (> 35 ms) with L/R decorrelation
            val lateStart = minOf(ir.tapCount - 1, (sr * 0.035).toInt())
            var lateEnergyL = 0.0
            var diffEnergy = 0.0
            for (i in lateStart until ir.tapCount) {
                lateEnergyL += ir.leftTaps[i] * ir.leftTaps[i]
                val d = ir.leftTaps[i] - ir.rightTaps[i]
                diffEnergy += d * d
            }
            assertTrue("Expected late tail energy > 0 at $sr Hz", lateEnergyL > 0.0005)
            assertTrue("Expected stereo decorrelation in late reverb at $sr Hz", diffEnergy > lateEnergyL * 0.25)

            // No significant DC offset
            val meanL = ir.leftTaps.sum() / ir.tapCount
            assertTrue("Expected near-zero DC mean at $sr Hz, got $meanL", abs(meanL) < 0.01)

            val tailTotal = erEnergy + lateEnergyL
            val drrRatio = (ir.leftTaps[0] * ir.leftTaps[0]) / tailTotal.coerceAtLeast(1e-9)
            drrRatios.add(drrRatio)
        }

        // Direct-to-reverb energy ratio must stay consistent across 44.1k .. 192k
        val minDrr = drrRatios.min()
        val maxDrr = drrRatios.max()
        assertTrue(
            "Expected sample-rate-invariant DRR across 44.1k..192k (min=$minDrr, max=$maxDrr)",
            maxDrr / minDrr.coerceAtLeast(1e-6) < 1.8
        )

        // Summary covers 20 Hz .. 22.5 kHz
        val ir48 = FirImpulseEngine.createBuiltInImpulse("Studio Room IR", 48000, 65536)
        val summary = FirImpulseEngine.computeSummary(ir48, isActive = true)
        assertTrue(summary.fftFreqsHz.first() <= 21f)
        assertTrue(summary.fftFreqsHz.last() >= 22000f)
        assertTrue(summary.fftMagnitudeDb.all { it in -60f..60f && it.isFinite() })
    }

    @Test
    fun `external custom wav ir remains completely unmodified while fir gain supports plus minus 60 dB at 0_1 dB persistence`() {
        val sampleRate = 48000
        val count = 2048
        val rawL = FloatArray(count)
        val rawR = FloatArray(count)
        rawL[0] = 0.0f // leading zero untouched
        rawL[25] = 1.9f // unnormalized peak > 1.0 untouched
        rawR[25] = -1.4f
        rawL[count - 1] = 0.15f // trailing sample untouched

        val wavBytes = buildStereoFloat32Wav(sampleRate, rawL, rawR)
        val parsed = FirImpulseEngine.parseWavBytes(wavBytes, "RawUnmodified.wav", "content://test/raw.wav")!!
        assertEquals(count, parsed.tapCount)
        assertEquals(0.0, parsed.leftTaps[0], 1e-6)
        assertEquals(1.9, parsed.leftTaps[25], 1e-5)
        assertEquals(-1.4, parsed.rightTaps[25], 1e-5)
        assertEquals(0.15, parsed.leftTaps[count - 1], 1e-5)

        val store = DspPreferencesStore(context)
        val settings = DspSettings(
            isMasterDspEnabled = true,
            convolution = FirConvolutionConfig(
                isEnabled = true,
                profileName = "Harman In-Ear 2019v2 Target",
                preGainDb = -57.3f,
                wetDryMix = 0.9f
            ),
            peqBands = listOf(
                PeqBand(0, 20f, 60.0f, 1.41f, PeqFilterType.PEAKING, true),
                PeqBand(1, 22500f, -60.0f, 0.71f, PeqFilterType.HIGH_SHELF, true)
            )
        )
        store.saveSettings(settings)
        val reloaded = store.loadSettings()
        assertEquals(-57.3f, reloaded.convolution.preGainDb, 0.01f)
        assertEquals(20f, reloaded.peqBands[0].freqHz, 0.1f)
        assertEquals(60.0f, reloaded.peqBands[0].gainDb, 0.01f)
        assertEquals(22500f, reloaded.peqBands[1].freqHz, 0.1f)
        assertEquals(-60.0f, reloaded.peqBands[1].gainDb, 0.01f)
    }

    @Test
    fun `peq biquads remain finite and bounded at 20hz-20khz plus minus 24db corners across 44_1k to 192k`() {
        val sampleRates = listOf(44100, 48000, 96000, 192000)
        val testConfigs = listOf(
            PeqBand(0, 20f, 24f, 0.5f, PeqFilterType.LOW_SHELF, true),
            PeqBand(1, 20f, -24f, 12.0f, PeqFilterType.PEAKING, true),
            PeqBand(2, 20000f, 24f, 0.71f, PeqFilterType.HIGH_SHELF, true),
            PeqBand(3, 20000f, -24f, 8.0f, PeqFilterType.PEAKING, true),
            PeqBand(4, 20f, 0f, 0.707f, PeqFilterType.HIGH_PASS, true, slopeDbPerOct = 24),
            PeqBand(5, 20000f, 0f, 0.707f, PeqFilterType.LOW_PASS, true, slopeDbPerOct = 24)
        )

        for (sr in sampleRates) {
            for (band in testConfigs) {
                val coeffs = BiquadFilter.computeCoefficients(
                    type = band.filterType,
                    freq = band.freqHz,
                    gainDb = band.gainDb,
                    q = band.qFactor,
                    sampleRate = sr
                )
                assertTrue(coeffs.b0.isFinite() && coeffs.b1.isFinite() && coeffs.b2.isFinite())
                assertTrue(coeffs.a1.isFinite() && coeffs.a2.isFinite())

                val processor = DspProcessor()
                val settings = DspSettings(
                    isMasterDspEnabled = true,
                    is64BitProcessingEnabled = true,
                    peqBands = listOf(band),
                    replayGain = ReplayGainConfig(preventClipping = false)
                )
                processor.updateFilters(settings, sr)
                val buf = FloatArray(1024 * 2) { i ->
                    (0.05 * sin(2.0 * PI * 1000.0 * (i / 2) / sr)).toFloat()
                }
                processor.processStereoFloats(buf, buf.size, settings)
                assertTrue("Non-finite output at sr=$sr band=$band", buf.all { it.isFinite() })
                processor.release()
            }
        }
    }

    @Test
    fun `all six refined built-in presets load cleanly with 64-bit disabled and valid curves`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = DspPresetRepository(db.dspPresetDao())
            repo.seedBuiltInPresetsIfEmpty()
            val presets = repo.allPresets.first()
            assertEquals(6, presets.size)

            presets.forEach { preset ->
                val resolved = repo.applyPresetToSettings(preset, DspSettings())
                assertFalse("${preset.name} must keep 64-bit OFF", resolved.is64BitProcessingEnabled)
                assertTrue("${preset.name} should have PEQ bands", resolved.peqBands.isNotEmpty())
                val curve1k = DspProcessor.evaluateTotalCurveDb(resolved.peqBands, 1000.0, 48000)
                assertTrue(curve1k.isFinite())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `global smooth anti-clipping leaves safe signals unity-unchanged and caps +18db overshoot without NaN`() {
        val processor = DspProcessor()
        val frames = 1024
        val neutralSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = false,
            replayGain = ReplayGainConfig(isEnabled = false, preampGainDb = 0f, preventClipping = true)
        )
        processor.updateFilters(neutralSettings, 48000)

        val safeIn = FloatArray(frames * 2) { i ->
            (0.5 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat()
        }
        val safeWork = safeIn.copyOf()
        processor.processStereoFloats(safeWork, safeWork.size, neutralSettings)
        var maxDiff = 0f
        for (i in safeWork.indices) {
            maxDiff = maxOf(maxDiff, abs(safeWork[i] - safeIn[i]))
        }
        assertTrue("Safe 0.5 peak signal must remain untouched (unity), maxDiff=$maxDiff", maxDiff < 1e-6f)

        // +18 dB PEQ boost on 0.5 amplitude sine -> large overshoot, must be cleanly limited <= 1.0
        val hotSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(PeqBand(0, 1000f, 18.0f, 1.41f, PeqFilterType.PEAKING, true)),
            replayGain = ReplayGainConfig(isEnabled = false, preampGainDb = 0f, preventClipping = true)
        )
        var latestClip: DspClipTelemetry? = null
        processor.onClipTelemetry = { latestClip = it }
        processor.reset()
        processor.updateFilters(hotSettings, 48000)

        val hotBuf = FloatArray(4096 * 2) { i ->
            (0.5 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat()
        }
        processor.processStereoFloats(hotBuf, hotBuf.size, hotSettings)
        assertTrue("All anti-clipped samples must stay finite", hotBuf.all { it.isFinite() })
        assertTrue("All anti-clipped samples must stay within [-1.0, 1.0]", hotBuf.all { it in -1.0f..1.0f })
        assertNotNull(latestClip)
        assertTrue("Telemetry must still report pre-limiter overshoot > 1.0", latestClip!!.preLimiterPeakLinear > 1.0f)

        // FIR-aware headroom estimation includes FIR preGain
        val firSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = false,
            convolution = FirConvolutionConfig(
                isEnabled = true,
                profileName = "Dirac Identity (Unity Impulse)",
                wetDryMix = 1.0f,
                preGainDb = 10.0f
            )
        )
        val firIr = FirImpulseEngine.createBuiltInImpulse("Dirac Identity (Unity Impulse)", 48000, 1024)
        val firSummary = FirImpulseEngine.computeSummary(firIr, isActive = true)
        val (boostDb, recPreamp) = DspProcessor.computePresetClipHeadroom(firSettings, 48000, firSummary)
        assertTrue("FIR +10 dB preGain should contribute to predicted peak boost ($boostDb)", boostDb > 9.0f)
        assertTrue("FIR +10 dB preGain should trigger negative recommended preamp ($recPreamp)", recPreamp <= -9.5f)
        processor.release()
    }

    @Test
    fun `peq and fir inspector ui accept plus minus 60 dB inputs 0_1 dB steps and 0 dB neutral reset`() {
        var dspState by mutableStateOf(
            DspSettings(
                isMasterDspEnabled = true,
                isPeqEnabled = true,
                peqBands = listOf(PeqBand(0, 1000f, 6.0f, 1.41f, PeqFilterType.PEAKING, true)),
                convolution = FirConvolutionConfig(isEnabled = true, profileName = "Studio Room IR", preGainDb = 0f)
            )
        )

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspState,
                    presets = emptyList(),
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { dspState = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        // Enter +58.5 dB on PEQ Gain
        composeTestRule.onNodeWithTag("peq_gain_input").performScrollTo().performTextReplacement("58.5")
        composeTestRule.onNodeWithTag("peq_gain_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(58.5f, dspState.peqBands[0].gainDb, 0.05f)

        // Enter -59.0 dB on PEQ Gain
        composeTestRule.onNodeWithTag("peq_gain_input").performScrollTo().performTextReplacement("-59")
        composeTestRule.onNodeWithTag("peq_gain_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(-59.0f, dspState.peqBands[0].gainDb, 0.05f)

        // 0 dB neutral reset
        composeTestRule.onNodeWithTag("peq_gain_reset_zero").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(0f, dspState.peqBands[0].gainDb, 0.01f)

        // Scroll outer AcousticsScreen back up to stage tab bar before switching to FIR Convolution
        composeTestRule.onNodeWithTag("studio_dsp_status_line").performScrollTo()
        composeTestRule.onNodeWithTag("dsp_stage_fir_convolution").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fir_pregain_input").performScrollTo().performTextReplacement("-57.5")
        composeTestRule.onNodeWithTag("fir_pregain_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(-57.5f, dspState.convolution.preGainDb, 0.05f)

        composeTestRule.onNodeWithTag("fir_pregain_inc").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(-57.4f, dspState.convolution.preGainDb, 0.05f)

        composeTestRule.onNodeWithTag("fir_pregain_reset_zero").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(0f, dspState.convolution.preGainDb, 0.01f)
    }

    @Test
    fun `widget artwork decodes via track fallback, invalidates on track change, survives process restart, and never recycles shared cache`() {
        val tempDir = File(context.cacheDir, "widget_art_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val pngStream = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, pngStream)
            bmp.recycle()
            File(tempDir, "cover.png").writeBytes(pngStream.toByteArray())
            val audioFile = File(tempDir, "song_a.flac").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

            // Track A has null artworkUri so widget MUST decode via trackFallback (external cover.png)
            CinencciMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = "Track Alpha",
                artist = "Artist Alpha",
                album = "Album Alpha",
                isPlaying = true,
                artworkDrawable = null,
                artworkUri = null,
                positionMs = 10_000L,
                durationMs = 180_000L,
                isShuffle = false,
                repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                trackUri = audioFile.toURI().toString(),
                trackFilePath = audioFile.absolutePath,
                trackSignatureHash = "sig_alpha"
            )
            CinencciMusicWidgetProvider.flushPendingArtworkJobsForTest()

            val decodedA = CinencciMusicWidgetProvider.getLastDecodedArtworkBitmapForTest()
            assertNotNull("Expected widget to decode folder cover via trackFallback", decodedA)
            assertFalse("Decoded widget bitmap must not be recycled", decodedA!!.isRecycled)

            // Verify SharedPreferences snapshot survives simulated process restart (clearing in-memory widget state)
            CinencciMusicWidgetProvider.resetInMemoryStateForTest()
            val provider = CinencciMusicWidgetProvider()
            provider.onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf(1))
            CinencciMusicWidgetProvider.flushPendingArtworkJobsForTest()

            assertEquals("Track Alpha", CinencciMusicWidgetProvider.getLastTrackTitleForTest())
            val restoredAfterRestart = CinencciMusicWidgetProvider.getLastDecodedArtworkBitmapForTest()
            assertNotNull("Widget artwork must restore cleanly after process restart", restoredAfterRestart)
            assertFalse(restoredAfterRestart!!.isRecycled)

            // Switching to Track B without artwork must immediately clear Track A's bitmap (no stale cover!)
            CinencciMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = "Track Beta (No Art)",
                artist = "Artist Beta",
                album = "Album Beta",
                isPlaying = true,
                artworkDrawable = null,
                artworkUri = null,
                positionMs = 0L,
                durationMs = 120_000L,
                trackUri = "demo://no_art_beta",
                trackFilePath = "/nonexistent/beta.flac",
                trackSignatureHash = "sig_beta"
            )
            // Immediately after call (even before decode finishes), old Track A bitmap must be cleared
            assertNull(CinencciMusicWidgetProvider.getLastDecodedArtworkBitmapForTest())
            CinencciMusicWidgetProvider.flushPendingArtworkJobsForTest()
            assertNull(CinencciMusicWidgetProvider.getLastDecodedArtworkBitmapForTest())

            // Ensure shared ArtworkManager cache bitmap was never recycled
            val stillInCache = ArtworkManager.loadSampledBitmapBlocking(
                context = context,
                source = File(tempDir, "cover.png").absolutePath,
                targetWidth = 192,
                targetHeight = 192
            )
            assertNotNull(stillInCache)
            assertFalse("Shared ArtworkManager bitmap must never be recycled by widget", stillInCache!!.isRecycled)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `all five distinct cinencci home screen widgets update cleanly with shared state and artwork`() {
        val mgr = AppWidgetManager.getInstance(context)
        CinencciMusicWidgetProvider.updatePlaybackState(
            context = context,
            title = "Midnight Glass",
            artist = "Cinencci Ensemble",
            album = "Noir Sessions",
            isPlaying = true,
            artworkDrawable = null,
            artworkUri = null,
            positionMs = 45_000L,
            durationMs = 180_000L,
            isShuffle = true,
            repeatMode = PlaybackRepeatMode.REPEAT_ONE
        )

        val providers = listOf(
            CinencciMusicWidgetProvider(),
            com.example.ui.widget.CinencciCompactWidgetProvider(),
            com.example.ui.widget.CinencciCoverWidgetProvider(),
            com.example.ui.widget.CinencciFrostWidgetProvider(),
            com.example.ui.widget.CinencciStudioWidgetProvider()
        )
        providers.forEachIndexed { idx, provider ->
            provider.onUpdate(context, mgr, intArrayOf(100 + idx))
        }
        CinencciMusicWidgetProvider.flushPendingArtworkJobsForTest()
        assertEquals("Midnight Glass", CinencciMusicWidgetProvider.getLastTrackTitleForTest())
    }

    @Test
    fun `obsidian graphite and misty white themes replace cyan teal and studio widget enlarges cover art`() {
        assertTrue(DarkCinencciPalette.isDark)
        assertFalse(LightCinencciPalette.isDark)
        // Ensure old bright cyan/teal accent is replaced with muted platinum on Obsidian Graphite
        assertFalse(DarkCinencciPalette.electricCyan.value == 0xFF00D9F5UL)
        assertEquals(0xFF07080AL, (DarkCinencciPalette.pitchBlack.value shr 32).toLong() and 0xFFFFFFFFL)
        assertEquals(0xFFF7FAFDL, (LightCinencciPalette.elevatedSurface.value shr 32).toLong() and 0xFFFFFFFFL)

        // Verify Studio editorial widget expands cover art frame to fill available space
        val studioRoot = LayoutInflater.from(context).inflate(R.layout.widget_cinencci_studio_editorial, null)
        val artFrame = studioRoot.findViewById<FrameLayout>(R.id.widget_album_art_frame)
        assertNotNull(artFrame)
        val lp = artFrame.layoutParams as LinearLayout.LayoutParams
        assertEquals(LinearLayout.LayoutParams.MATCH_PARENT, lp.width)
        assertTrue("Expected Studio widget cover art to expand via weight", lp.weight > 0f)

        // Verify all 5 widget XML layouts inflate cleanly
        listOf(
            R.layout.widget_cinencci_glass,
            R.layout.widget_cinencci_compact_pill,
            R.layout.widget_cinencci_square_cover,
            R.layout.widget_cinencci_light_frost,
            R.layout.widget_cinencci_studio_editorial
        ).forEach { layoutRes ->
            val view = LayoutInflater.from(context).inflate(layoutRes, null)
            assertNotNull(view.findViewById<android.view.View>(R.id.widget_album_art))
        }
    }

    private fun buildStereoFloat32Wav(sampleRate: Int, left: FloatArray, right: FloatArray): ByteArray {
        val numFrames = left.size
        val dataSize = numFrames * 2 * 4
        val totalSize = 36 + dataSize
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(3) // IEEE_FLOAT
        buf.putShort(2) // Stereo
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 8)
        buf.putShort(8)
        buf.putShort(32)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        for (i in 0 until numFrames) {
            buf.putFloat(left[i])
            buf.putFloat(right[i])
        }
        return buf.array()
    }
}
