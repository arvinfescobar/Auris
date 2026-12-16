package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.example.audio.analysis.NativeSpectralKernel
import com.example.audio.analysis.SpectralChannelMode
import com.example.audio.analysis.SpectralConfig
import com.example.audio.analysis.SpectralFreqRange
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralSourcePoint
import com.example.audio.analysis.SpectralStatus
import com.example.audio.analysis.SpectralTelemetryState
import com.example.audio.analysis.SpectralWindowType
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqBandUtils
import com.example.audio.dsp.PeqFilterType
import com.example.audio.stems.StemSettings
import com.example.ui.components.dsp.SpectralObservatoryPanel
import com.example.ui.screens.AcousticsScreen
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class SpectralObservatoryAndPeqTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `native spectral kernel fallback detects exact peak frequencies at 8192 and 16384 fft`() {
        val kernel = NativeSpectralKernel()
        val sr = 48000
        val numBins = SpectralTelemetryState.SPECTRAL_LOG_BINS

        fun assertPeakForTone(toneHz: Float, fftSize: Int, window: SpectralWindowType) {
            val left = FloatArray(fftSize) { i ->
                (0.5 * sin(2.0 * PI * toneHz * i / sr)).toFloat()
            }
            val right = left.copyOf()
            val outMain = FloatArray(numBins)
            val outRight = FloatArray(numBins)
            val stats = FloatArray(4)

            val ok = kernel.computeLogSpectrum(
                leftSamples = left,
                rightSamples = right,
                fftSize = fftSize,
                sampleRateHz = sr,
                windowType = window,
                channelMode = SpectralChannelMode.LR_SUM,
                computeStereoRight = false,
                minFreqHz = 20f,
                maxFreqHz = 20000f,
                numBins = numBins,
                outMainDb = outMain,
                outRightDb = outRight,
                outStats = stats
            )
            assertTrue(ok)
            var peakCol = 0
            var peakDb = -200f
            for (c in 0 until numBins) {
                if (outMain[c] > peakDb) {
                    peakDb = outMain[c]
                    peakCol = c
                }
            }
            val detectedFreq = 20.0 * (20000.0 / 20.0).pow(peakCol.toDouble() / (numBins - 1))
            val relErr = abs(detectedFreq - toneHz) / toneHz
            assertTrue("Expected near $toneHz Hz at FFT=$fftSize, got $detectedFreq Hz", relErr < 0.06)
            assertTrue("Expected peak > -15 dBFS, got $peakDb", peakDb > -15f)
        }

        assertPeakForTone(440f, 8192, SpectralWindowType.HANN)
        assertPeakForTone(4000f, 16384, SpectralWindowType.BLACKMAN_HARRIS)
        kernel.release()
    }

    @Test
    fun `observatory engine separates pre post output taps transitions status and renders cursor`() {
        val engine = SpectralObservatoryEngine()
        val sr = 48000
        val frames = 10000
        val preBuf = FloatArray(frames * 2)
        val postBuf = FloatArray(frames * 2)
        val outBuf = FloatArray(frames * 2)

        for (i in 0 until frames) {
            val preSample = (0.45 * sin(2.0 * PI * 300.0 * i / sr)).toFloat()
            val postSample = (0.45 * sin(2.0 * PI * 2400.0 * i / sr)).toFloat()
            val outSample = (0.45 * sin(2.0 * PI * 6200.0 * i / sr)).toFloat()
            preBuf[i * 2] = preSample
            preBuf[i * 2 + 1] = preSample
            postBuf[i * 2] = postSample
            postBuf[i * 2 + 1] = postSample
            outBuf[i * 2] = outSample
            outBuf[i * 2 + 1] = outSample
        }

        engine.markPlaybackActive(true)
        val now = System.currentTimeMillis()
        engine.pushInterleavedFloats(SpectralSourcePoint.PRE_DSP, preBuf, preBuf.size, sr, 32, 2)
        engine.pushInterleavedFloats(SpectralSourcePoint.POST_DSP, postBuf, postBuf.size, sr, 32, 2)
        engine.pushInterleavedFloats(SpectralSourcePoint.OUTPUT_STREAM, outBuf, outBuf.size, sr, 24, 2)

        // Default POST_DSP
        engine.processWorkerStepNow(now)
        val postTelemetry = engine.telemetry.value
        assertEquals(SpectralStatus.LIVE, postTelemetry.status)
        assertEquals(SpectralSourcePoint.POST_DSP, postTelemetry.sourcePoint)
        assertEquals(48000, postTelemetry.sampleRateHz)

        fun peakBinFreq(spec: FloatArray): Double {
            var maxIdx = 0
            var maxVal = -200f
            spec.forEachIndexed { idx, v ->
                if (v > maxVal) {
                    maxVal = v
                    maxIdx = idx
                }
            }
            return 20.0 * (20000.0 / 20.0).pow(maxIdx.toDouble() / (spec.size - 1))
        }

        val postPeakHz = peakBinFreq(postTelemetry.spectrumDb)
        assertTrue("Expected POST_DSP peak near 2400 Hz, got $postPeakHz", abs(postPeakHz - 2400.0) < 250.0)

        // Switch to PRE_DSP
        engine.updateConfig { it.copy(sourcePoint = SpectralSourcePoint.PRE_DSP) }
        engine.processWorkerStepNow(now + 40L)
        val prePeakHz = peakBinFreq(engine.telemetry.value.spectrumDb)
        assertTrue("Expected PRE_DSP peak near 300 Hz, got $prePeakHz", abs(prePeakHz - 300.0) < 60.0)

        // Switch to OUTPUT_STREAM
        engine.updateConfig { it.copy(sourcePoint = SpectralSourcePoint.OUTPUT_STREAM) }
        engine.processWorkerStepNow(now + 80L)
        val outState = engine.telemetry.value
        val outPeakHz = peakBinFreq(outState.spectrumDb)
        assertEquals(24, outState.bitDepth)
        assertTrue("Expected OUTPUT_STREAM peak near 6200 Hz, got $outPeakHz", abs(outPeakHz - 6200.0) < 600.0)

        // Waterfall pixel generation & cursor inspection
        val pixels = IntArray(SpectralTelemetryState.SPECTRAL_LOG_BINS * SpectralObservatoryEngine.WATERFALL_ROWS)
        assertTrue(engine.copyWaterfallArgbPixels(pixels))
        assertTrue(pixels.any { it != 0 && it != 0xFF06080C.toInt() })

        val cursor = engine.sampleCursorMeasurement(0.5f, 0.1f)
        assertTrue(cursor.freqHz in 20f..20000f)
        assertTrue("Historical cursor timeOffsetSec should be <= 0s, got ${cursor.timeOffsetSec}", cursor.timeOffsetSec <= 0f)

        // Freeze preserves FROZEN status
        engine.setFrozen(true)
        engine.processWorkerStepNow(now + 120L)
        assertEquals(SpectralStatus.FROZEN, engine.telemetry.value.status)

        // Unfreeze + playback stopped -> IDLE
        engine.setFrozen(false)
        engine.markPlaybackActive(false)
        engine.processWorkerStepNow(now + 160L)
        assertEquals(SpectralStatus.IDLE, engine.telemetry.value.status)

        // Active playback but expired tap -> UNAVAILABLE
        engine.markPlaybackActive(true)
        engine.processWorkerStepNow(now + 5000L)
        assertEquals(SpectralStatus.UNAVAILABLE, engine.telemetry.value.status)

        engine.shutdown()
    }

    @Test
    fun `peq band utils insert in largest log gap without overlapping 1000hz and keep ascending order`() {
        val initial = listOf(
            PeqBand(0, 60f, 2f, 1.0f, PeqFilterType.LOW_SHELF, true),
            PeqBand(1, 250f, -1.5f, 1.4f, PeqFilterType.PEAKING, true),
            PeqBand(2, 1000f, 0f, 1.4f, PeqFilterType.PEAKING, true),
            PeqBand(3, 8000f, 3f, 1.0f, PeqFilterType.HIGH_SHELF, true)
        )

        val (afterInsert1, idx1) = PeqBandUtils.insertBandInLargestGap(initial)
        assertEquals(5, afterInsert1.size)
        // Strictly ascending frequency order and matching bandIndex values
        for (i in 0 until afterInsert1.lastIndex) {
            assertTrue(afterInsert1[i].freqHz <= afterInsert1[i + 1].freqHz)
            assertEquals(i, afterInsert1[i].bandIndex)
        }
        // Gap between 1000 and 8000 is sqrt(1000*8000)=2828 Hz — definitely not stacked on 1000 Hz!
        assertNotEquals(1000f, afterInsert1[idx1].freqHz, 20f)
        assertTrue(afterInsert1[idx1].freqHz > 1500f && afterInsert1[idx1].freqHz < 5000f)

        // Insert another band — must pick a different gap and keep ascending order
        val (afterInsert2, idx2) = PeqBandUtils.insertBandInLargestGap(afterInsert1)
        assertEquals(6, afterInsert2.size)
        assertNotEquals(afterInsert1[idx1].freqHz, afterInsert2[idx2].freqHz, 20f)
        for (i in 0 until afterInsert2.lastIndex) {
            assertTrue(afterInsert2[i].freqHz <= afterInsert2[i + 1].freqHz)
            assertEquals(i, afterInsert2[i].bandIndex)
        }

        // Moving B1 frequency from 60 Hz up to 4500 Hz re-orders bands ascending and tracks new index
        val moved = afterInsert2[0].copy(freqHz = 4500f)
        val (reordered, newMovedIdx) = PeqBandUtils.updateBandAndSortByFrequency(afterInsert2, 0, moved)
        assertEquals(4500f, reordered[newMovedIdx].freqHz, 0.1f)
        assertTrue("Expected B1 moved to >=4500 Hz to land after lower bands", newMovedIdx > 0)
        for (i in 0 until reordered.lastIndex) {
            assertTrue(reordered[i].freqHz <= reordered[i + 1].freqHz)
            assertEquals(i, reordered[i].bandIndex)
        }
    }

    @Test
    fun `peq canvas defaults locked prevents accidental drag and unlocks via toggle`() {
        var settings by mutableStateOf(
            DspSettings(
                isMasterDspEnabled = true,
                peqBands = DspSettings().peqBands.take(5).mapIndexed { i, b -> b.copy(bandIndex = i) }
            )
        )

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = settings,
                    presets = emptyList(),
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { settings = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        // Default state must be LOCKED
        composeTestRule.onNodeWithTag("peq_canvas_lock_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithText("LOCKED").assertIsDisplayed()

        val initialBands = settings.peqBands.toList()
        composeTestRule.onNodeWithTag("peq_response_canvas").performTouchInput {
            swipeUp()
            swipeRight()
        }
        // Dragging while locked must NOT modify preset or band values
        assertEquals(initialBands, settings.peqBands)

        // Unlock canvas
        composeTestRule.onNodeWithTag("peq_canvas_lock_toggle").performClick()
        composeTestRule.onNodeWithText("DRAG ON").assertIsDisplayed()

        // Dragging after unlock edits the band
        composeTestRule.onNodeWithTag("peq_response_canvas").performTouchInput {
            swipeUp()
        }
        assertNotEquals(initialBands, settings.peqBands)
    }

    @Test
    fun `peq direct numeric frequency input sorts bands and dsp guide infographic displays curves and modules`() {
        var settings by mutableStateOf(
            DspSettings(
                isMasterDspEnabled = true,
                peqBands = listOf(
                    PeqBand(0, 80f, 0f, 1.0f, PeqFilterType.LOW_SHELF, true),
                    PeqBand(1, 500f, 0f, 1.41f, PeqFilterType.PEAKING, true),
                    PeqBand(2, 4000f, 0f, 1.41f, PeqFilterType.PEAKING, true)
                )
            )
        )

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = settings,
                    presets = emptyList(),
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { settings = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        // Add Band places new band inside largest gap and preserves ascending order
        composeTestRule.onNodeWithTag("add_peq_band_button").performScrollTo().performClick()
        assertEquals(4, settings.peqBands.size)
        for (i in 0 until settings.peqBands.lastIndex) {
            assertTrue(settings.peqBands[i].freqHz <= settings.peqBands[i + 1].freqHz)
        }

        // Select B1 and enter 9500 Hz via direct numeric input + IME Done
        composeTestRule.onNodeWithTag("peq_band_chip_0").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("peq_freq_input").performScrollTo().performTextReplacement("9500")
        composeTestRule.onNodeWithTag("peq_freq_input").performImeAction()

        assertTrue(settings.peqBands.any { abs(it.freqHz - 9500f) < 1f })
        // Must remain sorted ascending after numeric entry
        for (i in 0 until settings.peqBands.lastIndex) {
            assertTrue(settings.peqBands[i].freqHz <= settings.peqBands[i + 1].freqHz)
        }

        // Open DSP Tools Infographic Guide
        composeTestRule.onNodeWithTag("dsp_tools_infographic_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("dsp_infographic_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bell (Peaking EQ)").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Notch Filter").fetchSemanticsNodes().isNotEmpty())

        // Switch to DSP Modules tab inside Infographic
        composeTestRule.onNodeWithTag("infographic_tab_1").performClick()
        composeTestRule.onNodeWithText("FIR Convolution Engine").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dsp_infographic_close_button").performClick()
    }

    @Test
    fun `spectral observatory panel switches monitoring points tools settings and fullscreen dialog`() {
        val engine = SpectralObservatoryEngine()
        var telemetry by mutableStateOf(
            SpectralTelemetryState(
                status = SpectralStatus.LIVE,
                sourcePoint = SpectralSourcePoint.POST_DSP,
                sampleRateHz = 96000,
                bitDepth = 24,
                channelCount = 2,
                isPlaybackActive = true,
                spectrumDb = FloatArray(SpectralTelemetryState.SPECTRAL_LOG_BINS) { -48f },
                peakHoldDb = FloatArray(SpectralTelemetryState.SPECTRAL_LOG_BINS) { -42f }
            )
        )
        var config by mutableStateOf(SpectralConfig())
        var frozen by mutableStateOf(false)
        var fullscreenOpened = false

        composeTestRule.setContent {
            CinencciTheme {
                SpectralObservatoryPanel(
                    telemetry = telemetry,
                    config = config,
                    isFrozen = frozen,
                    copyWaterfallPixels = { engine.copyWaterfallArgbPixels(it) },
                    sampleCursor = { x, y -> engine.sampleCursorMeasurement(x, y) },
                    onUpdateConfig = { transform -> config = transform(config) },
                    onToggleFreeze = { frozen = it },
                    onResetPeakHold = {},
                    onToggleFullscreen = { fullscreenOpened = true }
                )
            }
        }

        // Verify source tabs and technical strip render accurately without emojis
        composeTestRule.onNodeWithTag("spectral_observatory_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectral_source_pre_dsp").performScrollTo().performClick()
        assertEquals(SpectralSourcePoint.PRE_DSP, config.sourcePoint)

        composeTestRule.onNodeWithTag("spectral_source_output_stream").performScrollTo().performClick()
        assertEquals(SpectralSourcePoint.OUTPUT_STREAM, config.sourcePoint)

        // Toggle Freeze, Peak Hold, Stereo L/R, and Zoom
        composeTestRule.onNodeWithTag("observatory_tool_freeze").performScrollTo().performClick()
        assertTrue(frozen)
        composeTestRule.onNodeWithTag("observatory_tool_peak_hold").performScrollTo().performClick()
        assertFalse(config.peakHoldEnabled)
        composeTestRule.onNodeWithTag("observatory_tool_stereo").performScrollTo().performClick()
        assertTrue(config.stereoSplitEnabled)
        composeTestRule.onNodeWithTag("observatory_tool_zoom").performScrollTo().performClick()
        assertEquals(SpectralFreqRange.SUB_BASS, config.freqRange)

        // Fullscreen callback wired
        composeTestRule.onNodeWithTag("observatory_tool_fullscreen").performScrollTo().performClick()
        assertTrue(fullscreenOpened)

        // Open Settings sheet and verify FFT size & Window selection + trade-off note
        composeTestRule.onNodeWithTag("observatory_tool_settings").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("spectral_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectral_cfg_fft_16384").performScrollTo().performClick()
        assertEquals(16384, config.fftSize)
        composeTestRule.onNodeWithTag("spectral_cfg_win_blackman_harris").performScrollTo().performClick()
        assertEquals(SpectralWindowType.BLACKMAN_HARRIS, config.windowType)
        composeTestRule.onNodeWithTag("spectral_resolution_tradeoff_note").performScrollTo().assertIsDisplayed()

        engine.shutdown()
    }
}
