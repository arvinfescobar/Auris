package com.example

import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.bluetooth.BluetoothBitrateEstimator
import com.example.audio.bluetooth.BluetoothBitrateProvenance
import com.example.audio.decoder.AndeBenchmarkEngine
import com.example.audio.decoder.DirectWavPcmReader
import com.example.audio.dsp.BiquadFilter
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqBandUtils
import com.example.audio.dsp.PeqFilterType
import com.example.audio.dsp.ReplayGainConfig
import com.example.audio.dsp.WsolaTimeStretcher
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.ShakeSensitivity
import com.example.audio.engine.ShakeToShuffleDetector
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.audio.engine.StreamLockdownController
import com.example.audio.engine.TransferEngineMode
import com.example.audio.hal.DirectHalManager
import com.example.audio.stems.StemSettings
import com.example.data.art.ArtworkManager
import com.example.data.art.RawArtworkCapabilityEvaluator
import com.example.data.db.DspPresetDao
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.data.scanner.BackgroundEnrichmentEngine
import com.example.ui.components.AudiophileHeader
import com.example.ui.components.InformationAndSupportSection
import com.example.ui.screens.AcousticsScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.CinencciTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CinencciImprovementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `peq and fir support plus minus 60 db at 20hz to 22_5khz with finite anti-clipped processing`() {
        val sampleRates = listOf(48000, 96000, 192000)
        for (sr in sampleRates) {
            val highFreq = if (sr == 48000) 22500f else 22500f
            val boostCoeffs = BiquadFilter.computeCoefficients(
                type = PeqFilterType.PEAKING,
                freq = highFreq,
                gainDb = 60.0f,
                q = 1.41f,
                sampleRate = sr
            )
            assertTrue(boostCoeffs.b0.isFinite() && boostCoeffs.a1.isFinite() && boostCoeffs.a2.isFinite())

            val cutCoeffs = BiquadFilter.computeCoefficients(
                type = PeqFilterType.HIGH_SHELF,
                freq = 22500f,
                gainDb = -60.0f,
                q = 0.71f,
                sampleRate = sr
            )
            assertTrue(cutCoeffs.b0.isFinite() && cutCoeffs.a1.isFinite() && cutCoeffs.a2.isFinite())
        }

        // Band insertion uses full 20..22500 Hz span cleanly
        val twoEdgeBands = listOf(
            PeqBand(0, 20f, 0f, 0.71f, PeqFilterType.LOW_SHELF, true),
            PeqBand(1, 22500f, 0f, 0.71f, PeqFilterType.HIGH_SHELF, true)
        )
        val (expanded, insertedIdx) = PeqBandUtils.insertBandInLargestGap(twoEdgeBands)
        assertEquals(3, expanded.size)
        assertTrue(expanded[insertedIdx].freqHz in 20f..22500f)

        // +60 dB PEQ boost remains finite and clamped inside [-1.0, 1.0] under anti-clipping
        val processor = DspProcessor()
        var clipTelemetry: DspClipTelemetry? = null
        processor.onClipTelemetry = { clipTelemetry = it }
        val extremeSettings = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(PeqBand(0, 1000f, 60.0f, 1.41f, PeqFilterType.PEAKING, true)),
            convolution = FirConvolutionConfig(isEnabled = false, preGainDb = -59.7f),
            replayGain = ReplayGainConfig(isEnabled = false, preventClipping = true)
        )
        processor.updateFilters(extremeSettings, 96000)
        val buf = FloatArray(4096 * 2) { i ->
            (0.25 * sin(2.0 * PI * 1000.0 * (i / 2) / 96000.0)).toFloat()
        }
        processor.processStereoFloats(buf, buf.size, extremeSettings)
        assertTrue(buf.all { it.isFinite() && it in -1.0f..1.0f })
        assertNotNull(clipTelemetry)
        assertTrue(clipTelemetry!!.preLimiterPeakLinear > 1.0f)
        processor.release()

        // Persistence preserves 0.1 dB precision up to ±60 dB and 22.5 kHz
        val store = DspPreferencesStore(context)
        val toSave = DspSettings(
            isMasterDspEnabled = true,
            peqBands = listOf(PeqBand(0, 22500f, -59.8f, 2.0f, PeqFilterType.PEAKING, true)),
            convolution = FirConvolutionConfig(isEnabled = true, preGainDb = 59.3f)
        )
        store.saveSettings(toSave)
        val loaded = store.loadSettings()
        assertEquals(22500f, loaded.peqBands[0].freqHz, 0.05f)
        assertEquals(-59.8f, loaded.peqBands[0].gainDb, 0.01f)
        assertEquals(59.3f, loaded.convolution.preGainDb, 0.01f)
    }

    @Test
    fun `fir computeSummary covers up to 22_5khz at 96khz without artificial 20khz rolloff`() {
        val sr = 96000
        val dirac = FirImpulseEngine.createBuiltInImpulse("Dirac Identity (Unity Impulse)", sr, 1024)
        val summary = FirImpulseEngine.computeSummary(dirac, isActive = true)
        assertTrue(summary.fftFreqsHz.first() <= 21f)
        assertTrue("Expected top frequency >= 22400 Hz, got ${summary.fftFreqsHz.last()}", summary.fftFreqsHz.last() >= 22400f)
        // Dirac identity stays flat ~0 dB through 22.5 kHz
        assertEquals(0.0f, summary.fftMagnitudeDb.last(), 0.25f)
    }

    @Test
    fun `wsola time stretcher handles pitch-locked and varispeed cleanly across 0_5x to 2_0x`() {
        val stretcher = WsolaTimeStretcher()
        val sr = 48000
        val inputFrames = 8192
        val input = FloatArray(inputFrames * 2) { i ->
            (0.4 * sin(2.0 * PI * 440.0 * (i / 2) / sr)).toFloat()
        }

        // 1.0x passthrough preserves sample count and content
        val passOut = stretcher.processStereoFloats(input, input.size, sr, speed = 1.0f, pitchLock = true)
        assertEquals(input.size, passOut.size)

        // 1.5x pitch-locked compresses duration (~2/3 frames) with finite outputs
        stretcher.reset()
        val fastPitchLock = stretcher.processStereoFloats(input, input.size, sr, speed = 1.5f, pitchLock = true)
        val fastTail = stretcher.flush(sr, speed = 1.5f, pitchLock = true)
        val totalFastSamples = fastPitchLock.size + fastTail.size
        assertTrue(totalFastSamples > 0)
        assertTrue(totalFastSamples < input.size)
        assertTrue(fastPitchLock.all { it.isFinite() && it in -1.0f..1.0f })

        // 0.75x pitch-locked expands duration (> input frames)
        stretcher.reset()
        val slowPitchLock = stretcher.processStereoFloats(input, input.size, sr, speed = 0.75f, pitchLock = true)
        val slowTail = stretcher.flush(sr, speed = 0.75f, pitchLock = true)
        assertTrue(slowPitchLock.size + slowTail.size > input.size)
        assertTrue(slowPitchLock.all { it.isFinite() && it in -1.0f..1.0f })

        // 1.25x varispeed (pitch unlocked) produces clean finite cubic output
        stretcher.reset()
        val variOut = stretcher.processStereoFloats(input, input.size, sr, speed = 1.25f, pitchLock = false)
        val variTail = stretcher.flush(sr, speed = 1.25f, pitchLock = false)
        assertTrue(variOut.size + variTail.size > 0)
        assertTrue(variOut.all { it.isFinite() && it in -1.0f..1.0f })
    }

    @Test
    fun `bluetooth bitrate estimator reports stack values or codec estimates cleanly without inventing rates`() {
        val ldacHq96 = BluetoothBitrateEstimator.estimate(
            codecType = BluetoothBitrateEstimator.CODEC_LDAC,
            sampleRateHz = 96000,
            channelCount = 2,
            codecSpecific1 = BluetoothBitrateEstimator.LDAC_HQ
        )
        assertEquals(990, ldacHq96.bitrateKbps)
        assertEquals(BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG, ldacHq96.provenance)

        val ldacAbr = BluetoothBitrateEstimator.estimate(
            codecType = BluetoothBitrateEstimator.CODEC_LDAC,
            sampleRateHz = 96000,
            channelCount = 2,
            codecSpecific1 = BluetoothBitrateEstimator.LDAC_ABR
        )
        assertEquals(0, ldacAbr.bitrateKbps)
        assertEquals(BluetoothBitrateProvenance.NOT_EXPOSED, ldacAbr.provenance)

        val aacStack = BluetoothBitrateEstimator.estimate(
            codecType = BluetoothBitrateEstimator.CODEC_AAC,
            sampleRateHz = 48000,
            channelCount = 2,
            codecSpecific1 = 320_000L
        )
        assertEquals(320, aacStack.bitrateKbps)
        assertEquals(BluetoothBitrateProvenance.STACK_REPORTED, aacStack.provenance)

        val aptxHd44 = BluetoothBitrateEstimator.estimate(
            codecType = BluetoothBitrateEstimator.CODEC_APTX_HD,
            sampleRateHz = 44100,
            channelCount = 2
        )
        assertEquals(529, aptxHd44.bitrateKbps)
        assertEquals(BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG, aptxHd44.provenance)

        val unknownCodec = BluetoothBitrateEstimator.estimate(
            codecType = 999,
            sampleRateHz = 48000,
            channelCount = 2
        )
        assertEquals(0, unknownCodec.bitrateKbps)
        assertEquals(BluetoothBitrateProvenance.NOT_EXPOSED, unknownCodec.provenance)
    }

    @Test
    fun `raw artwork capability evaluator blocks constrained hardware and scales cap on flagship devices`() {
        val flagship = RawArtworkCapabilityEvaluator.evaluate(
            totalRamMb = 8192L,
            availRamMb = 2400L,
            isLowRamDevice = false,
            cpuCores = 8,
            is64Bit = true,
            maxHeapMb = 512L,
            heavyDspActive = false
        )
        assertTrue(flagship.isSupported)
        assertEquals(2048, flagship.maxRecommendedPx)

        val flagshipHeavyDsp = RawArtworkCapabilityEvaluator.evaluate(
            totalRamMb = 8192L,
            availRamMb = 2400L,
            isLowRamDevice = false,
            cpuCores = 8,
            is64Bit = true,
            maxHeapMb = 512L,
            heavyDspActive = true
        )
        assertTrue(flagshipHeavyDsp.isSupported)
        assertEquals(1024, flagshipHeavyDsp.maxRecommendedPx)

        val lowRamBlocked = RawArtworkCapabilityEvaluator.evaluate(
            totalRamMb = 2048L,
            availRamMb = 600L,
            isLowRamDevice = true,
            cpuCores = 4,
            is64Bit = true,
            maxHeapMb = 192L
        )
        assertFalse(lowRamBlocked.isSupported)
        assertEquals(512, lowRamBlocked.maxRecommendedPx)

        val memoryPressureBlocked = RawArtworkCapabilityEvaluator.evaluate(
            totalRamMb = 8192L,
            availRamMb = 300L,
            isLowRamDevice = false,
            cpuCores = 8,
            is64Bit = true,
            maxHeapMb = 512L
        )
        assertFalse(memoryPressureBlocked.isSupported)

        val bit32Blocked = RawArtworkCapabilityEvaluator.evaluate(
            totalRamMb = 4096L,
            availRamMb = 1200L,
            isLowRamDevice = false,
            cpuCores = 8,
            is64Bit = false,
            maxHeapMb = 256L
        )
        assertFalse(bit32Blocked.isSupported)
    }

    @Test
    fun `stream lockdown never engages without policy permission and verified mmap exclusive`() {
        val controller = StreamLockdownController(context)
        try {
            val disabled = controller.evaluateAndApply(
                toggleEnabled = false,
                isPlaying = true,
                isMmapExclusiveVerified = true
            )
            assertFalse(disabled.isLockedDownActive)

            val sharedPathBlocked = controller.evaluateAndApply(
                toggleEnabled = true,
                isPlaying = true,
                isMmapExclusiveVerified = false
            )
            assertFalse(sharedPathBlocked.isLockedDownActive)
            assertFalse(sharedPathBlocked.isMmapExclusiveActive)
        } finally {
            controller.release()
        }
    }

    @Test
    fun `ab loop millisecond precision bookmarks sequential queue and preamp combine with playback speed`() {
        assertEquals("1:05.042", TrackBookmark.formatMsPrecision(65_042L))
        val loopBookmark1 = TrackBookmark(
            id = 1L,
            trackId = 10L,
            signatureHash = "sig_bm",
            name = "Chorus A",
            timestampMs = 42_125L,
            endTimestampMs = 58_750L
        )
        val loopBookmark2 = TrackBookmark(
            id = 2L,
            trackId = 10L,
            signatureHash = "sig_bm",
            name = "Bridge B",
            timestampMs = 15_005L,
            endTimestampMs = 28_500L
        )
        assertTrue(loopBookmark1.isLoopRegion)
        assertEquals("0:42.125 → 0:58.750", loopBookmark1.rangeFormatted)

        val engine = AudioEngine(context)
        try {
            val track = Track(
                id = 10L,
                uri = "demo://bm",
                filePath = "demo://bm",
                title = "Bookmark Suite",
                artist = "Ensemble",
                album = "Live",
                durationMs = 240_000L,
                sampleRate = 96000,
                bitDepth = 24,
                bitrateKbps = 4608,
                format = "FLAC",
                fileSizeBytes = 100_000L,
                signatureHash = "sig_bm"
            )
            engine.playTrack(track)

            // Play all bookmarks sorts ascending by timestampMs while preserving independent speed & preamp
            engine.setPlaybackSpeed(1.35f)
            engine.setAbLoopPreampDb(-4.2f)
            engine.playAllBookmarks(listOf(loopBookmark1, loopBookmark2))

            val bmState = engine.bookmarkPlaybackState.value
            assertTrue(bmState.isActive)
            assertEquals(listOf(2L, 1L), bmState.bookmarks.map { it.id })
            assertEquals(15_005L, bmState.bookmarks.getOrNull(bmState.activeIndex)?.timestampMs)
            assertEquals(2L, bmState.activeBookmarkId)
            assertEquals(1.35f, engine.playbackSpeed.value, 0.001f)
            assertEquals(-4.2f, engine.settings.value.abLoopPreampDb, 0.01f)

            // Preamp enforces bounds [-24, +12] dB at 0.1 dB granularity
            engine.setAbLoopPreampDb(18.5f)
            assertEquals(12.0f, engine.settings.value.abLoopPreampDb, 0.01f)
            engine.setAbLoopPreampDb(-35.0f)
            assertEquals(-24.0f, engine.settings.value.abLoopPreampDb, 0.01f)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `lyrics parser preserves unicode korean russian symbols and emojis verbatim`() {
        val raw = "\uFEFF" + """
            [ti:안녕 / Привет ♫]
            [00:01.250]안녕 세상아 ✨
            [00:04.50]Привет, мир — музыка ♪♡
            [00:08.10]Café & 東京 🎧🔥
        """.trimIndent()

        val track = Track(
            id = 5L,
            uri = "demo://unicode",
            filePath = "demo://unicode",
            title = "Unicode",
            artist = "Global",
            album = "World",
            durationMs = 120_000L,
            sampleRate = 48000,
            bitDepth = 24,
            bitrateKbps = 2304,
            format = "FLAC",
            fileSizeBytes = 10_000L,
            signatureHash = "sig_uni",
            lyricsRaw = raw
        )

        val parsed = track.parseLyrics()
        assertEquals(3, parsed.size)
        assertEquals(1250L, parsed[0].timeMs)
        assertEquals("안녕 세상아 ✨", parsed[0].text)
        assertEquals(4500L, parsed[1].timeMs)
        assertEquals("Привет, мир — музыка ♪♡", parsed[1].text)
        assertEquals(8100L, parsed[2].timeMs)
        assertEquals("Café & 東京 🎧🔥", parsed[2].text)
    }

    @Test
    fun `engine preferences persist theme mode raw pcm direct pcm coexistence and lyrics settings`() {
        val store = EnginePreferencesStore(context)
        val saved = AudiophileSettings(
            outputEngine = OutputEngineType.AUDIOTRACK_DIRECT,
            isBitPerfectEnabled = true,
            isRawPcmEnabled = true,
            themeMode = AppThemeMode.LIGHT,
            isAdaptiveDmaBufferEnabled = false,
            isStreamLockdownEnabled = true,
            isLockdownMuteAlarms = true,
            lyricsAutoMmapSyncEnabled = false,
            lyricsManualOffsetMs = -350L,
            lyricsFontSizeSp = 22f,
            abLoopPreampDb = -2.4f,
            isNowPlayingSpectrumEnabled = true,
            spectrumVisualizerStyle = SpectrumVisualizerStyle.MIRROR_PULSE,
            spectrumVisualizerDamping = SpectrumVisualizerDamping.RESPONSIVE,
            spectrumVisualizerShowPeaks = false,
            isShakeToShuffleEnabled = false,
            shakeSensitivity = ShakeSensitivity.FIRM
        )
        store.saveSettings(saved)
        val loaded = store.loadSettings()

        assertTrue(loaded.isBitPerfectEnabled)
        assertTrue(loaded.isRawPcmEnabled)
        assertEquals(AppThemeMode.LIGHT, loaded.themeMode)
        assertFalse(loaded.isAdaptiveDmaBufferEnabled)
        assertTrue(loaded.isStreamLockdownEnabled)
        assertTrue(loaded.isLockdownMuteAlarms)
        assertFalse(loaded.lyricsAutoMmapSyncEnabled)
        assertEquals(-350L, loaded.lyricsManualOffsetMs)
        assertEquals(22f, loaded.lyricsFontSizeSp, 0.01f)
        assertEquals(-2.4f, loaded.abLoopPreampDb, 0.01f)
        assertTrue(loaded.isNowPlayingSpectrumEnabled)
        assertEquals(SpectrumVisualizerStyle.MIRROR_PULSE, loaded.spectrumVisualizerStyle)
        assertEquals(SpectrumVisualizerDamping.RESPONSIVE, loaded.spectrumVisualizerDamping)
        assertFalse(loaded.spectrumVisualizerShowPeaks)
        assertFalse(loaded.isShakeToShuffleEnabled)
        assertEquals(ShakeSensitivity.FIRM, loaded.shakeSensitivity)

        // Direct HAL plans Bluetooth honestly as 16-bit and capable USB DAC cleanly under Raw PCM
        val btPlan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 96000,
            sourceBitDepth = 24,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(48000),
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_16BIT),
            isBluetoothDevice = true,
            preferRawPcm = true
        )
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, btPlan.androidEncoding)
        assertTrue(btPlan.bitDepthReduced)

        val usbPlan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 192000,
            sourceBitDepth = 24,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(44100, 48000, 96000, 192000),
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_32BIT),
            isUsbDevice = true,
            preferRawPcm = true
        )
        assertEquals(192000, usbPlan.sampleRateHz)
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, usbPlan.androidEncoding)
        assertFalse(usbPlan.sampleRateConverted)
    }

    @Test
    fun `priority dnd lockdown never applies total silence allows media and restores prior state`() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        val initialPolicy = NotificationManager.Policy(
            NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or NotificationManager.Policy.PRIORITY_CATEGORY_CALLS,
            NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS,
            NotificationManager.Policy.PRIORITY_SENDERS_STARRED
        )
        nm.notificationPolicy = initialPolicy

        val controller = StreamLockdownController(context)
        try {
            val active = controller.evaluateAndApply(
                toggleEnabled = true,
                isPlaying = true,
                isMmapExclusiveVerified = true,
                muteAlarms = false
            )
            assertTrue(active.isLockedDownActive)
            assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
            assertNotEquals(NotificationManager.INTERRUPTION_FILTER_NONE, nm.currentInterruptionFilter)
            val engagedCats = nm.notificationPolicy.priorityCategories
            assertTrue((engagedCats and NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA) != 0)
            assertTrue((engagedCats and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) != 0)

            // Updating muteAlarms to true excludes alarms category while keeping PRIORITY filter & MEDIA allowed
            val alarmMuted = controller.evaluateAndApply(
                toggleEnabled = true,
                isPlaying = true,
                isMmapExclusiveVerified = true,
                muteAlarms = true
            )
            assertTrue(alarmMuted.isLockedDownActive)
            assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
            val updatedCats = nm.notificationPolicy.priorityCategories
            assertTrue((updatedCats and NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA) != 0)
            assertEquals(0, updatedCats and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS)

            // Disabling lockdown restores prior filter & policy cleanly
            val disabled = controller.evaluateAndApply(
                toggleEnabled = false,
                isPlaying = true,
                isMmapExclusiveVerified = true,
                muteAlarms = true
            )
            assertFalse(disabled.isLockedDownActive)
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
            assertEquals(initialPolicy.priorityCategories, nm.notificationPolicy.priorityCategories)
        } finally {
            controller.release()
        }
    }

    @Test
    fun `artwork manager keeps 1080px now playing display cache separate from 512px library thumbnails`() {
        val bmp = Bitmap.createBitmap(1600, 1600, Bitmap.Config.ARGB_8888)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        val pngBytes = baos.toByteArray()
        bmp.recycle()

        val thumbPath = ArtworkManager.persistThumbnailArtwork(
            context = context,
            cacheKey = "test_art_album_1",
            bytes = pngBytes,
            maxDimension = ArtworkManager.LIBRARY_THUMBNAIL_MAX_PX
        )
        val dispPath = ArtworkManager.persistThumbnailArtwork(
            context = context,
            cacheKey = "test_art_album_1",
            bytes = pngBytes,
            maxDimension = ArtworkManager.NOW_PLAYING_DISPLAY_MAX_PX
        )

        assertNotNull(thumbPath)
        assertNotNull(dispPath)
        assertNotEquals(thumbPath, dispPath)
        assertTrue(File(thumbPath!!).name.startsWith("thumb_"))
        assertTrue(File(dispPath!!).name.startsWith("disp1080_"))

        val thumbBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(thumbPath, thumbBounds)
        assertTrue(maxOf(thumbBounds.outWidth, thumbBounds.outHeight) <= 512)

        val dispBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(dispPath, dispBounds)
        assertTrue(maxOf(dispBounds.outWidth, dispBounds.outHeight) <= 1080)
        assertTrue(maxOf(dispBounds.outWidth, dispBounds.outHeight) > 512)
    }

    @Test
    fun `auto preamp locks first per-track gain uses replaygain metadata resets to zero and ignores mid-track clip telemetry`() {
        // 1. Resets cleanly to 0.0 dB when no clipping or boost is predicted
        val flatSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(PeqBand(0, 1000f, 0.0f, 1.41f, PeqFilterType.PEAKING, true)),
            replayGain = ReplayGainConfig(isEnabled = true, preampGainDb = -4.5f, preventClipping = true)
        )
        assertEquals(0.0f, DspProcessor.resolveAutoPreampDb(flatSettings, 48000), 0.001f)

        // 2. Uses embedded track ReplayGain metadata + DSP boost headroom
        val boostedSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(PeqBand(0, 100f, 6.0f, 1.0f, PeqFilterType.PEAKING, true)),
            replayGain = ReplayGainConfig(isEnabled = true, preampGainDb = 0.0f, preventClipping = true)
        )
        val noMetaPreamp = DspProcessor.resolveAutoPreampDb(boostedSettings, 48000)
        assertTrue(noMetaPreamp <= -5.5f)
        val withMetaPreamp = DspProcessor.resolveAutoPreampDb(
            settings = boostedSettings,
            sampleRate = 48000,
            trackReplayGainDb = -3.2f,
            trackReplayGainPeak = 0.95f
        )
        assertTrue(withMetaPreamp < noMetaPreamp)

        // 3. Parses ReplayGain metadata from ID3v2 TXXX bytes cleanly
        val descBytes = "REPLAYGAIN_TRACK_GAIN\u0000-4.75 dB".toByteArray(Charsets.ISO_8859_1)
        val frameSize = 1 + descBytes.size
        val tagSize = 10 + frameSize
        val id3 = ByteArray(10 + tagSize)
        id3[0] = 'I'.code.toByte(); id3[1] = 'D'.code.toByte(); id3[2] = '3'.code.toByte()
        id3[3] = 3; id3[4] = 0; id3[5] = 0
        id3[6] = ((tagSize shr 21) and 0x7F).toByte()
        id3[7] = ((tagSize shr 14) and 0x7F).toByte()
        id3[8] = ((tagSize shr 7) and 0x7F).toByte()
        id3[9] = (tagSize and 0x7F).toByte()
        id3[10] = 'T'.code.toByte(); id3[11] = 'X'.code.toByte(); id3[12] = 'X'.code.toByte(); id3[13] = 'X'.code.toByte()
        id3[14] = ((frameSize shr 24) and 0xFF).toByte()
        id3[15] = ((frameSize shr 16) and 0xFF).toByte()
        id3[16] = ((frameSize shr 8) and 0xFF).toByte()
        id3[17] = (frameSize and 0xFF).toByte()
        id3[20] = 0 // ISO-8859-1 encoding
        System.arraycopy(descBytes, 0, id3, 21, descBytes.size)
        val (parsedGain, _) = BackgroundEnrichmentEngine.extractReplayGainFromBytes(id3, "test.mp3")
        assertNotNull(parsedGain)
        assertEquals(-4.75f, parsedGain!!, 0.01f)

        // 4. AudioEngine locks initial track preamp and recalculates only on DSP change or next track
        val engine = AudioEngine(context)
        try {
            val rgTrack = Track(
                id = 90L,
                uri = "demo://rg",
                filePath = "demo://rg",
                title = "RG Test",
                artist = "Cinencci",
                album = "Lab",
                durationMs = 180_000L,
                sampleRate = 48000,
                bitDepth = 24,
                bitrateKbps = 2304,
                format = "FLAC",
                fileSizeBytes = 100_000L,
                signatureHash = "sig_rg",
                replayGainTrackDb = -3.0f,
                replayGainTrackPeak = 1.0f
            )
            engine.updateDspSettings(boostedSettings)
            val preampBeforeTrack = engine.dspSettings.value.replayGain.preampGainDb
            engine.playTrack(rgTrack)
            val preampLockedForTrack = engine.dspSettings.value.replayGain.preampGainDb
            assertTrue(preampLockedForTrack < preampBeforeTrack)

            // Re-applying identical track maintains initial value; resetting to flat clears back to 0.0 dB
            engine.updateDspSettings(flatSettings)
            // With RG metadata -3.0 dB on track, active flat EQ gives -3.0 dB until next clean track
            assertEquals(-3.0f, engine.dspSettings.value.replayGain.preampGainDb, 0.05f)

            val cleanTrack = rgTrack.copy(id = 91L, signatureHash = "sig_clean", replayGainTrackDb = null, replayGainTrackPeak = null)
            engine.playTrackList(listOf(cleanTrack), 0)
            assertEquals(0.0f, engine.dspSettings.value.replayGain.preampGainDb, 0.001f)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `adaptive dma buffer plan scales with connection path rate dsp load underruns and respects manual fixed toggle`() {
        val mmapClean48k = DirectHalManager.computeAdaptiveDmaPlan(
            isAdaptiveEnabled = true,
            baseProfile = LatencyProfile.ULTRA_LOW,
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveEnabled = true,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isUsbDevice = false,
            isBluetoothDevice = false,
            isWiredAnalog = true,
            sampleRateHz = 48000,
            bitDepth = 24,
            nativeBurstFrames = 192,
            isHeavyDspActive = false,
            recentUnderruns = 0
        )
        assertTrue(mmapClean48k.isAdaptiveApplied)
        assertEquals(384, mmapClean48k.effectiveTargetFrames)
        assertEquals("LOW_LATENCY", mmapClean48k.requestedPerformanceModeLabel)

        val usbHiResFir = DirectHalManager.computeAdaptiveDmaPlan(
            isAdaptiveEnabled = true,
            baseProfile = LatencyProfile.ULTRA_LOW,
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveEnabled = true,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isUsbDevice = true,
            isBluetoothDevice = false,
            isWiredAnalog = false,
            sampleRateHz = 192000,
            bitDepth = 24,
            nativeBurstFrames = 192,
            isHeavyDspActive = true,
            recentUnderruns = 0
        )
        assertTrue(usbHiResFir.effectiveTargetFrames > mmapClean48k.effectiveTargetFrames)
        assertTrue(usbHiResFir.effectiveTargetFrames >= 8192)
        assertEquals("NONE", usbHiResFir.requestedPerformanceModeLabel)

        val btPlan = DirectHalManager.computeAdaptiveDmaPlan(
            isAdaptiveEnabled = true,
            baseProfile = LatencyProfile.ULTRA_LOW,
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveEnabled = true,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isUsbDevice = false,
            isBluetoothDevice = true,
            isWiredAnalog = false,
            sampleRateHz = 48000,
            bitDepth = 16,
            nativeBurstFrames = 192,
            isHeavyDspActive = false,
            recentUnderruns = 2
        )
        assertTrue(btPlan.effectiveTargetFrames >= 4096)

        val manualFixed = DirectHalManager.computeAdaptiveDmaPlan(
            isAdaptiveEnabled = false,
            baseProfile = LatencyProfile.STUDIO_4K,
            outputEngine = OutputEngineType.AUDIOTRACK_DIRECT,
            isMmapExclusiveEnabled = false,
            transferEngineMode = TransferEngineMode.STANDARD_PCM,
            isUsbDevice = true,
            isBluetoothDevice = false,
            isWiredAnalog = false,
            sampleRateHz = 192000,
            bitDepth = 24,
            nativeBurstFrames = 192,
            isHeavyDspActive = true,
            recentUnderruns = 3
        )
        assertFalse(manualFixed.isAdaptiveApplied)
        assertEquals(LatencyProfile.STUDIO_4K.frames, manualFixed.effectiveTargetFrames)
    }

    @Test
    fun `builtin peq and fir presets maintain accurate calibrated output across paths while custom wav ir stays untouched`() {
        // 1. All built-in presets maintain <= 0 dB net worst-case boost across 20 Hz .. 22.5 kHz
        for (preset in DspPresetRepository.builtInPresets()) {
            val resolved = DspPresetRepository.resolvePresetSettings(preset, DspSettings())
            val (netBoost, _) = DspProcessor.computePresetClipHeadroom(resolved, 48000)
            assertTrue("Preset ${preset.name} exceeded 0 dB headroom ($netBoost dB)", netBoost <= 0.1f)
        }

        // 2. syncBuiltInPresets preserves userNotes and custom user presets
        val fakeStore = mutableListOf(
            DspPresetEntity(
                id = 1L,
                name = "Harman IE 2019v2 Target",
                category = "Tonal",
                isBuiltIn = true,
                peqGainsCsv = "4.8,-1.2,0.0,0.0,3.0,1.0,-1.2",
                peqFreqsCsv = "35,200,500,1000,3000,6500,16000",
                peqQsCsv = "0.71,0.90,1.41,1.41,1.35,1.41,0.71",
                replayGainPreampDb = -4.5f,
                userNotes = "My favorite IEM note"
            ),
            DspPresetEntity(
                id = 2L,
                name = "My Custom Profile",
                category = "Custom",
                isBuiltIn = false,
                peqGainsCsv = "3.0,0.0,0.0,0.0,0.0,0.0,0.0",
                peqFreqsCsv = "20,125,500,1000,2000,6000,18000",
                peqQsCsv = "0.71,1.41,1.41,1.41,1.41,1.41,0.71"
            )
        )
        val fakeDao = object : DspPresetDao {
            private var nextId = 10L
            private val flow = MutableStateFlow(fakeStore.toList())
            override fun getAllPresets(): Flow<List<DspPresetEntity>> = flow
            override suspend fun getAllPresetsOnce(): List<DspPresetEntity> = fakeStore.toList()
            override suspend fun getPresetById(id: Long): DspPresetEntity? = fakeStore.firstOrNull { it.id == id }
            override suspend fun insertPreset(preset: DspPresetEntity): Long {
                val assigned = if (preset.id == 0L) nextId++ else preset.id
                fakeStore.removeAll { it.id == assigned }
                fakeStore.add(preset.copy(id = assigned))
                flow.value = fakeStore.toList()
                return assigned
            }
            override suspend fun updatePreset(preset: DspPresetEntity) {
                val idx = fakeStore.indexOfFirst { it.id == preset.id }
                if (idx >= 0) fakeStore[idx] = preset
                flow.value = fakeStore.toList()
            }
            override suspend fun renameCustomPreset(id: Long, newName: String) {}
            override suspend fun updatePresetNotes(id: Long, notes: String) {}
            override suspend fun deletePreset(id: Long) {}
            override suspend fun deleteAllBuiltInPresets() {
                fakeStore.removeAll { it.isBuiltIn }
            }
            override suspend fun getCount(): Int = fakeStore.size
        }
        runBlocking {
            DspPresetRepository(fakeDao).syncBuiltInPresets()
        }
        val syncedHarman = fakeStore.first { it.name == "Harman IE 2019v2 Target" }
        assertEquals("My favorite IEM note", syncedHarman.userNotes)
        assertEquals(-5.0f, syncedHarman.replayGainPreampDb, 0.01f)
        val keptCustom = fakeStore.firstOrNull { it.name == "My Custom Profile" }
        assertNotNull(keptCustom)
        assertEquals("3.0,0.0,0.0,0.0,0.0,0.0,0.0", keptCustom!!.peqGainsCsv)

        // 3. Built-in FIR 1 kHz reference calibration matches across 48kHz & 96kHz
        val harman48 = FirImpulseEngine.createBuiltInImpulse("Harman In-Ear 2019v2 Target", 48000, 4096)
        val harman96 = FirImpulseEngine.createBuiltInImpulse("Harman In-Ear 2019v2 Target", 96000, 8192)
        val sum48 = FirImpulseEngine.computeSummary(harman48, isActive = true)
        val sum96 = FirImpulseEngine.computeSummary(harman96, isActive = true)
        val idx1k48 = sum48.fftFreqsHz.indices.minByOrNull { abs(sum48.fftFreqsHz[it] - 1000f) } ?: 0
        val idx1k96 = sum96.fftFreqsHz.indices.minByOrNull { abs(sum96.fftFreqsHz[it] - 1000f) } ?: 0
        assertEquals(0.0f, sum48.fftMagnitudeDb[idx1k48], 0.3f)
        assertEquals(0.0f, sum96.fftMagnitudeDb[idx1k96], 0.3f)

        // 4. 32-bit float & 64-bit double TDF-II produce tight parity at extreme ±60 dB PEQ
        val proc32 = DspProcessor()
        val proc64 = DspProcessor()
        val extremeSettings64 = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(PeqBand(0, 1000f, -60.0f, 1.41f, PeqFilterType.PEAKING, true)),
            replayGain = ReplayGainConfig(isEnabled = true, preampGainDb = 0.0f, preventClipping = false)
        )
        val extremeSettings32 = extremeSettings64.copy(is64BitProcessingEnabled = false)
        proc64.updateFilters(extremeSettings64, 48000)
        proc32.updateFilters(extremeSettings32, 48000)
        val buf64 = FloatArray(1024 * 2) { i -> (0.5 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat() }
        val buf32 = buf64.copyOf()
        proc64.processStereoFloats(buf64, buf64.size, extremeSettings64)
        proc32.processStereoFloats(buf32, buf32.size, extremeSettings32)
        val maxDiff = buf64.indices.maxOf { abs(buf64[it] - buf32[it]) }
        assertTrue("Expected tight 32-bit/64-bit TDF-II parity, got maxDiff=$maxDiff", maxDiff < 0.01f)
        proc64.release()
        proc32.release()

        // 5. Custom WAV IR retains exact raw amplitude & sample count untouched
        val wavSamples = floatArrayOf(0.5f, -0.25f, 0.125f, 0.0f)
        val wavDataBytes = wavSamples.size * 4
        val wavBuf = ByteBuffer.allocate(44 + wavDataBytes).order(ByteOrder.LITTLE_ENDIAN)
        wavBuf.put("RIFF".toByteArray())
        wavBuf.putInt(36 + wavDataBytes)
        wavBuf.put("WAVE".toByteArray())
        wavBuf.put("fmt ".toByteArray())
        wavBuf.putInt(16)
        wavBuf.putShort(3) // IEEE Float
        wavBuf.putShort(1) // Mono
        wavBuf.putInt(48000)
        wavBuf.putInt(48000 * 4)
        wavBuf.putShort(4)
        wavBuf.putShort(32)
        wavBuf.put("data".toByteArray())
        wavBuf.putInt(wavDataBytes)
        wavSamples.forEach { wavBuf.putFloat(it) }

        val customIr = FirImpulseEngine.parseWavBytes(wavBuf.array(), "StudioRoom.wav")
        assertNotNull(customIr)
        assertTrue(customIr!!.isCustomFile)
        assertEquals(4, customIr.tapCount)
        assertEquals(0.5, customIr.leftTaps[0], 1e-6)
        assertEquals(-0.25, customIr.leftTaps[1], 1e-6)
        assertEquals(0.125, customIr.leftTaps[2], 1e-6)
        assertEquals(0.0, customIr.leftTaps[3], 1e-6)
    }

    @Test
    fun `now playing screen adapts cleanly across compact cover display and wide split-screen multi-window`() {
        val sampleTrack = Track(
            id = 77L,
            uri = "demo://responsive",
            filePath = "demo://responsive",
            title = "Aurora Glass",
            artist = "Studio Quartet",
            album = "Minimal Reference",
            durationMs = 210_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 24_000_000L,
            signatureHash = "sig_resp"
        )

        val testSignalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96 kHz • 24-bit",
            engineMode = "MMAP EXCLUSIVE",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96 kHz • 24-bit",
            bufferLatencyMs = 4.0f,
            dynamicRange = 144
        )

        // Compact cover / back display container (280dp x 360dp)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 280.dp, height = 360.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack,
                        isPlaying = true,
                        positionMs = 30_000L,
                        durationMs = 210_000L,
                        signalPath = testSignalPath,
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 0.85f,
                        analogVolumeDb = -2.0f,
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = {},
                        onSetSleepTimerEndOfTrack = {},
                        onSetAnalogVolume = {},
                        onOpenQueue = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_title").assertExists()
        composeTestRule.onNodeWithTag("now_playing_album_art").assertExists()
        composeTestRule.onNodeWithTag("playback_controls_container").assertExists()
        composeTestRule.onNodeWithTag("analog_volume_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("now_playing_volume_button").assertExists().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("volume_popup_panel").assertExists()
        composeTestRule.onNodeWithTag("analog_volume_slider").assertExists()
        composeTestRule.onNodeWithTag("volume_popup_routing_text").assertExists()
        composeTestRule.onNodeWithTag("volume_anti_clip_button").assertExists()
    }

    @Test
    fun `now playing screen renders two-pane split layout in wide landscape multi-window`() {
        val sampleTrack = Track(
            id = 78L,
            uri = "demo://landscape",
            filePath = "demo://landscape",
            title = "Noir Horizon",
            artist = "Cinencci Collective",
            album = "Expanded Stage",
            durationMs = 195_000L,
            sampleRate = 192000,
            bitDepth = 24,
            bitrateKbps = 9216,
            format = "FLAC",
            fileSizeBytes = 42_000_000L,
            signatureHash = "sig_land"
        )
        val landscapeSignalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "192 kHz • 24-bit",
            engineMode = "MMAP EXCLUSIVE",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "192 kHz • 24-bit",
            bufferLatencyMs = 4.0f,
            dynamicRange = 144
        )

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 720.dp, height = 400.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack,
                        isPlaying = false,
                        positionMs = 12_000L,
                        durationMs = 195_000L,
                        signalPath = landscapeSignalPath,
                        repeatMode = PlaybackRepeatMode.REPEAT_ALL,
                        isShuffle = true,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1.0f,
                        analogVolumeDb = 0.0f,
                        volumeLabel = "USB Hardware Volume",
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = {},
                        onSetSleepTimerEndOfTrack = {},
                        onSetAnalogVolume = {},
                        onOpenQueue = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_title").assertExists()
        composeTestRule.onNodeWithTag("now_playing_album_art").assertExists()
        composeTestRule.onNodeWithTag("playback_controls_container").assertExists()
        composeTestRule.onNodeWithTag("ab_loop_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("speed_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bookmarks_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sleep_timer_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_volume_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_queue_button").assertDoesNotExist()

        // Verify Volume button sits strictly right of Sleep Timer
        val sleepLeft = composeTestRule.onNodeWithTag("sleep_timer_button").getBoundsInRoot().left
        val volumeLeft = composeTestRule.onNodeWithTag("now_playing_volume_button").getBoundsInRoot().left
        assertTrue("Expected Volume right of Sleep Timer ($sleepLeft), got $volumeLeft", volumeLeft > sleepLeft)

        composeTestRule.onNodeWithTag("now_playing_volume_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("volume_popup_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("volume_popup_routing_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("analog_volume_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("volume_anti_clip_button").assertIsDisplayed()
    }

    @Test
    fun `misty white light theme provides gentle luminance and renders all 7 supported format references`() {
        var isLightPalette = false
        var canvasLuminance = 1.0f
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                val palette = CinencciColors
                isLightPalette = !palette.isDark
                canvasLuminance = (palette.pitchBlack.red + palette.pitchBlack.green + palette.pitchBlack.blue) / 3f
                InformationAndSupportSection()
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(isLightPalette)
        // Misty White canvas is noticeably gentler on eyes than glaring #FFFFFF (luminance < 0.96f)
        assertTrue("Expected soft misty white luminance < 0.96f, got $canvasLuminance", canvasLuminance < 0.96f)

        composeTestRule.onNodeWithText("References & Documentations").performClick()
        composeTestRule.waitForIdle()

        val expectedFormatTitles = listOf(
            "FLAC (.flac) — Free Lossless Audio Codec",
            "WAV (.wav) — RIFF WAVE Linear PCM",
            "MP3 (.mp3) — MPEG-1/2 Audio Layer III",
            "AAC (.aac) — Advanced Audio Coding (ADTS)",
            "M4A (.m4a) — MPEG-4 Audio (AAC & ALAC)",
            "ALAC (.alac / .m4a / .caf) — Apple Lossless",
            "AIFF / AIFC (.aif / .aiff / .aifc) — IFF PCM",
            "Ogg Vorbis (.ogg) — Vorbis I Audio",
            "Opus (.opus) — IETF Opus Interactive Codec"
        )
        for (title in expectedFormatTitles) {
            composeTestRule.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        }
        composeTestRule.onNodeWithText("Note on Proprietary Containers:", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `settings screen renders cleanly in misty white light glassmorphic theme`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    SettingsScreen(
                        settings = AudiophileSettings(themeMode = AppThemeMode.LIGHT),
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("theme_mode_light").assertExists()
        composeTestRule.onNodeWithTag("open_device_capabilities_button").assertExists()
    }

    @Test
    fun `acoustics screen renders cleanly in misty white light glassmorphic theme`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    AcousticsScreen(
                        dspSettings = DspSettings(),
                        presets = emptyList(),
                        stemSettings = StemSettings(),
                        onUpdateDspSettings = {},
                        onSaveCustomPreset = { _, _ -> },
                        onDeleteCustomPreset = {},
                        onApplyDspPreset = {},
                        onUpdateStemSettings = {},
                        onResetStemNeutral = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dsp_tools_infographic_button").assertExists()
        composeTestRule.onNodeWithTag("preset_tech_docs_button").assertExists()
        composeTestRule.onNodeWithTag("dsp_settings_button").assertExists()
    }

    @Test
    fun `audiophile header queue button outside now playing remains rendered`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                AudiophileHeader(
                    signalPath = SignalPathInfo(
                        sourceFormat = "FLAC",
                        sourceSpec = "96 kHz • 24-bit",
                        engineMode = "MMAP EXCLUSIVE",
                        isBitPerfect = true,
                        dspBypassed = true,
                        audioFlingerBypassed = true,
                        outputTarget = "USB DAC",
                        outputSpec = "96 kHz • 24-bit",
                        bufferLatencyMs = 4.0f,
                        dynamicRange = 144
                    ),
                    isScanning = false,
                    queueCount = 3,
                    onScanClick = {},
                    onQueueClick = {},
                    onSignalPathClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("CINENCCI").assertDoesNotExist()
        composeTestRule.onNodeWithTag("signal_path_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("header_queue_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
    fun `now playing vertical volume popup adjusts volume on swipe up and down, shows clip alert and svg guard button`() {
        var volume = 0.50f
        var guardEnabled = false
        val sampleTrack = Track(
            id = 91L,
            uri = "demo://popup",
            filePath = "demo://popup",
            title = "Midnight Glass",
            artist = "Cinencci Ensemble",
            album = "Studio Reference",
            durationMs = 200_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 28_000_000L,
            signatureHash = "sig_popup"
        )
        val signal = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96 kHz • 24-bit",
            engineMode = "MMAP EXCLUSIVE",
            isBitPerfect = false,
            dspBypassed = false,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96 kHz • 24-bit",
            bufferLatencyMs = 4.0f,
            dynamicRange = 144
        )

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 390.dp, height = 844.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack,
                        isPlaying = true,
                        positionMs = 20_000L,
                        durationMs = 200_000L,
                        signalPath = signal,
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = volume,
                        analogVolumeDb = (1f - volume) * -60f,
                        volumeLabel = "USB Hardware Volume",
                        isClippingDetected = true,
                        isVolumeAntiClippingGuardEnabled = guardEnabled,
                        onToggleVolumeAntiClippingGuard = { guardEnabled = it },
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = {},
                        onSetSleepTimerEndOfTrack = {},
                        onSetAnalogVolume = { volume = it },
                        onOpenQueue = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Cover art renders edge-to-edge horizontally as a true 1:1 square (not a full-screen background)
        val artBounds = composeTestRule.onNodeWithTag("now_playing_album_art").getBoundsInRoot()
        val artWidth = artBounds.right - artBounds.left
        val artHeight = artBounds.bottom - artBounds.top
        assertTrue("Expected edge-to-edge artwork width >= 388dp, got ${artWidth}", artWidth >= 388.dp)
        assertTrue("Expected true 1:1 square artwork (got ${artWidth} x ${artHeight})", (artWidth - artHeight) in (-1.dp)..1.dp)
        assertTrue("Expected artwork NOT to be a full-screen background (< 840dp), got ${artHeight}", artHeight < 840.dp)

        composeTestRule.onNodeWithTag("now_playing_volume_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("volume_popup_panel").assertIsDisplayed()
        composeTestRule.onNodeWithText("CLIP").assertIsDisplayed()
        composeTestRule.onNodeWithText("USB HARDWARE VOLUME").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Anti-Clipping Guard").assertIsDisplayed()

        // Swipe up increases volume; swipe down decreases volume
        composeTestRule.onNodeWithTag("analog_volume_slider").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        assertTrue("Swiping up on vertical slider must increase volume, got $volume", volume > 0.70f)

        composeTestRule.onNodeWithTag("analog_volume_slider").performTouchInput { swipeDown() }
        composeTestRule.waitForIdle()
        assertTrue("Swiping down on vertical slider must decrease volume, got $volume", volume < 0.30f)

        composeTestRule.onNodeWithTag("volume_anti_clip_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue("SVG Anti-Clipping Guard button must toggle enabled state", guardEnabled)
    }

    @Test
    fun `audio engine per-playback volume anti-clipping guard attenuates once on clipping boost and restores on clean signal`() {
        val engine = AudioEngine(context)
        try {
            engine.setAnalogVolume(0.85f)
            assertEquals(0.85f, engine.analogVolumeFraction.value, 0.02f)

            // Apply +9 dB PEQ peak boost without DSP compressor preventClipping -> clipping excess predicted
            val clippingPeq = listOf(
                PeqBand(
                    bandIndex = 0,
                    freqHz = 100f,
                    gainDb = 9.0f,
                    qFactor = 1.0f,
                    filterType = PeqFilterType.PEAKING,
                    isEnabled = true
                )
            )
            engine.updateDspSettings(
                DspSettings(
                    isMasterDspEnabled = true,
                    peqBands = clippingPeq,
                    replayGain = ReplayGainConfig(isEnabled = false, preventClipping = false, preampGainDb = 0f)
                )
            )

            engine.toggleVolumeAntiClippingGuard(true)
            assertTrue(engine.settings.value.isVolumeAntiClippingGuardEnabled)
            val guardedVolume = engine.analogVolumeFraction.value
            assertTrue("Expected guarded volume < 0.85f when clipping boost present, got $guardedVolume", guardedVolume < 0.84f)
            assertTrue("Expected negative attenuation telemetry, got ${engine.volumeGuardAttenuationDb.value}", engine.volumeGuardAttenuationDb.value < 0f)

            // Turning off Master DSP (clean track signal) restores baseline volume smoothly without oscillation
            engine.updateDspSettings(DspSettings(isMasterDspEnabled = false))
            assertEquals(0.85f, engine.analogVolumeFraction.value, 0.03f)
            assertEquals(0.0f, engine.volumeGuardAttenuationDb.value, 0.05f)
        } finally {
            engine.release()
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun `now playing removes signal badge, shows svg lyrics if present, preserves button order, inline sleep timer, and configurable spectrum`() {
        val noLyricsTrack = Track(
            id = 101L,
            uri = "demo://nolyr",
            filePath = "demo://nolyr",
            title = "Instrumental Study",
            artist = "Cinencci Soloists",
            album = "Quiet Room",
            durationMs = 180_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 20_000_000L,
            signatureHash = "sig_nolyr",
            lyricsRaw = null
        )
        val withLyricsTrack = noLyricsTrack.copy(
            id = 102L,
            signatureHash = "sig_lyr",
            lyricsRaw = "[00:01.00]Soft misty white light\n[00:04.00]Obsidian stillness"
        )
        val privateUsbSignal = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96 kHz • 24-bit",
            engineMode = "USB BIT-PERFECT",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96 kHz • 24-bit",
            bufferLatencyMs = 4.0f,
            dynamicRange = 144
        )

        var activeTrack by mutableStateOf(noLyricsTrack)
        var sleepRemainingSec by mutableStateOf<Int?>(null)
        var spectrumEnabled by mutableStateOf(false)
        var spectrumStyle by mutableStateOf(SpectrumVisualizerStyle.REFINED_BARS)
        var spectrumDamping by mutableStateOf(SpectrumVisualizerDamping.SILK)
        var spectrumPeaks by mutableStateOf(true)
        val sampleBands = FloatArray(64) { i -> (0.25f + (i % 8) * 0.08f).coerceIn(0f, 1f) }

        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = activeTrack,
                        isPlaying = true,
                        positionMs = 20_000L,
                        durationMs = 180_000L,
                        signalPath = privateUsbSignal,
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = sleepRemainingSec,
                        analogVolumeFraction = 0.8f,
                        analogVolumeDb = -6.0f,
                        spectrumBands = sampleBands,
                        isSpectrumVisualizerEnabled = spectrumEnabled,
                        spectrumVisualizerStyle = spectrumStyle,
                        spectrumVisualizerDamping = spectrumDamping,
                        spectrumVisualizerShowPeaks = spectrumPeaks,
                        onToggleSpectrumVisualizer = { spectrumEnabled = it },
                        onSelectSpectrumStyle = { spectrumStyle = it },
                        onSelectSpectrumDamping = { spectrumDamping = it },
                        onToggleSpectrumShowPeaks = { spectrumPeaks = it },
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = { mins -> sleepRemainingSec = mins?.let { it * 60 } },
                        onSetSleepTimerEndOfTrack = { sleepRemainingSec = -1 },
                        onSetAnalogVolume = {},
                        onOpenQueue = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Signal Path badge must NOT appear on Now Playing
        composeTestRule.onNodeWithTag("now_playing_signal_pill").assertDoesNotExist()

        // 2. Without lyrics, Lyrics button is hidden while Spectrum button is visible
        composeTestRule.onNodeWithTag("open_fullscreen_lyrics_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("now_playing_spectrum_button").assertIsDisplayed()

        // 3. Switch to track with lyrics -> SVG Lyrics button appears first in top bar
        activeTrack = withLyricsTrack
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("open_fullscreen_lyrics_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("now_playing_queue_button").assertDoesNotExist()
        val orderedTags = listOf(
            "open_fullscreen_lyrics_button",
            "now_playing_spectrum_button",
            "ab_loop_button",
            "speed_button",
            "bookmarks_button",
            "sleep_timer_button",
            "now_playing_volume_button"
        )
        val xPositions = orderedTags.map { tag ->
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed().getBoundsInRoot().left
        }
        for (i in 0 until xPositions.lastIndex) {
            assertTrue(
                "Expected ${orderedTags[i]} (${xPositions[i]}) strictly left of ${orderedTags[i + 1]} (${xPositions[i + 1]})",
                xPositions[i] < xPositions[i + 1]
            )
        }

        // 4. Sleep Timer opens non-dialog sheet with Quick Presets / custom input / Start Timer,
        //    then displays remaining minutes or Stop icon on the top-bar button
        composeTestRule.onNodeWithTag("sleep_timer_button").assertContentDescriptionEquals("Sleep Timer")
        composeTestRule.onNodeWithTag("sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sleep_timer_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("QUICK DURATION PRESETS").assertIsDisplayed()

        composeTestRule.onNodeWithTag("sleep_preset_30").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("start_sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(30 * 60, sleepRemainingSec)
        composeTestRule.onNodeWithTag("sleep_timer_minutes_text", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("30m", useUnmergedTree = true).assertIsDisplayed()

        // Reopen sheet to set custom duration
        composeTestRule.onNodeWithTag("sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sleep_custom_minutes_input").performTextReplacement("42")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("start_sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(42 * 60, sleepRemainingSec)
        composeTestRule.onNodeWithText("42m", useUnmergedTree = true).assertIsDisplayed()

        // End of Track mode updates button content description to Stop-at-End
        composeTestRule.onNodeWithTag("sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sleep_preset_end_of_track").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("start_sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(-1, sleepRemainingSec)
        composeTestRule.onNodeWithTag("sleep_timer_button")
            .assertContentDescriptionEquals("Sleep Timer: Stop after current track")

        // Turn Off resets sleep timer back to default Timer icon
        composeTestRule.onNodeWithTag("sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cancel_sleep_timer_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(null, sleepRemainingSec)
        composeTestRule.onNodeWithTag("sleep_timer_button").assertContentDescriptionEquals("Sleep Timer")

        // 5. Spectrum button opens popup config container first, then displays pure visualizer on cover art
        //    (no config buttons/text on album art) and turns off from inside config popup
        composeTestRule.onNodeWithTag("now_playing_spectrum_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(spectrumEnabled)
        composeTestRule.onNodeWithTag("spectrum_config_panel").assertIsDisplayed()

        composeTestRule.onNodeWithTag("spectrum_style_harmonic_ribbon").performClick()
        composeTestRule.waitForIdle()
        assertEquals(SpectrumVisualizerStyle.HARMONIC_RIBBON, spectrumStyle)

        composeTestRule.onNodeWithTag("spectrum_damping_responsive").performClick()
        composeTestRule.waitForIdle()
        assertEquals(SpectrumVisualizerDamping.RESPONSIVE, spectrumDamping)

        composeTestRule.onNodeWithTag("spectrum_peaks_toggle").performClick()
        composeTestRule.waitForIdle()
        assertFalse(spectrumPeaks)

        composeTestRule.onNodeWithTag("spectrum_apply_display_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(spectrumEnabled)
        composeTestRule.onNodeWithTag("spectrum_config_panel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("spectrum_style_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("STYLE").assertDoesNotExist()

        val artBounds = composeTestRule.onNodeWithTag("now_playing_album_art").assertIsDisplayed().getBoundsInRoot()
        val vizBounds = composeTestRule.onNodeWithTag("now_playing_spectrum_visualizer").assertIsDisplayed().getBoundsInRoot()
        assertTrue(
            "Expected visualizer (${vizBounds}) to render inside cover art (${artBounds})",
            vizBounds.left >= artBounds.left &&
                vizBounds.right <= artBounds.right &&
                vizBounds.top >= artBounds.top &&
                vizBounds.bottom <= artBounds.bottom
        )

        // Reopen config popup and turn off visualizer cleanly
        composeTestRule.onNodeWithTag("now_playing_spectrum_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("spectrum_config_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectrum_turn_off_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(spectrumEnabled)
        composeTestRule.onNodeWithTag("now_playing_spectrum_visualizer").assertDoesNotExist()
    }

    @Test
    fun `shake to shuffle detector requires multi impulse gesture honors sensitivity and enforces cooldown`() {
        var nowMs = 10_000L
        var callbackCount = 0
        val detector = ShakeToShuffleDetector(
            context = context,
            timeProviderMs = { nowMs },
            onShakeDetected = { callbackCount++ }
        )
        detector.setSensitivity(ShakeSensitivity.BALANCED)

        // Resting gravity (~1G) and single bump must not trigger
        assertFalse(detector.evaluateAcceleration(0f, 9.81f, 0f, nowMs))
        assertFalse(detector.evaluateAcceleration(28f, 0f, 0f, nowMs + 100L))

        // Second impulse outside 750ms gesture window resets instead of triggering
        assertFalse(detector.evaluateAcceleration(28f, 0f, 0f, nowMs + 950L))

        // Deliberate second impulse within 750ms window (>70ms gap) triggers shake
        assertTrue(detector.evaluateAcceleration(-28f, 0f, 0f, nowMs + 1_100L))

        // Cooldown (1800ms) blocks immediate follow-up shakes
        assertFalse(detector.evaluateAcceleration(28f, 0f, 0f, nowMs + 1_300L))
        assertFalse(detector.evaluateAcceleration(-28f, 0f, 0f, nowMs + 1_500L))

        // Sensitivity FIRM (3.25G) ignores ~2.4G motion while LIGHT (2.15G) triggers on it
        val afterCooldown = nowMs + 3_500L
        detector.setSensitivity(ShakeSensitivity.FIRM)
        assertFalse(detector.evaluateAcceleration(23.5f, 0f, 0f, afterCooldown))
        assertFalse(detector.evaluateAcceleration(-23.5f, 0f, 0f, afterCooldown + 120L))

        detector.setSensitivity(ShakeSensitivity.LIGHT)
        assertFalse(detector.evaluateAcceleration(23.5f, 0f, 0f, afterCooldown + 300L))
        assertTrue(detector.evaluateAcceleration(-23.5f, 0f, 0f, afterCooldown + 450L))
        assertEquals(0, callbackCount)
    }

    @Test
    fun `audio engine shuffleCurrentPlaylist randomizes active playlist keeping current track first and honors motion toggle`() {
        val engine = AudioEngine(context)
        try {
            val tracks = (1..5).map { idx ->
                Track(
                    id = idx.toLong(),
                    uri = "demo://shake_$idx",
                    filePath = "demo://shake_$idx",
                    title = "Movement $idx",
                    artist = "Ensemble",
                    album = "Suite",
                    durationMs = 180_000L,
                    sampleRate = 48000,
                    bitDepth = 24,
                    bitrateKbps = 2304,
                    format = "FLAC",
                    fileSizeBytes = 50_000L,
                    signatureHash = "sig_shake_$idx"
                )
            }
            engine.playTrackList(tracks, 0)
            engine.toggleShakeToShuffle(true)
            engine.setShakeSensitivity(ShakeSensitivity.BALANCED)

            // Deliberate two-impulse shake randomizes queue while preserving current track at index 0
            assertFalse(engine.evaluateMotionSampleForTest(29f, 0f, 0f, 20_000L))
            assertTrue(engine.evaluateMotionSampleForTest(-29f, 0f, 0f, 20_120L))

            assertTrue(engine.isShuffle.value)
            val firstOrder = engine.playbackQueue.value.map { it.id }
            assertEquals(tracks[0].id, firstOrder.first())
            assertEquals(tracks.map { it.id }.toSet(), firstOrder.toSet())

            // Re-shaking after cooldown stays in shuffle mode and produces a fresh upcoming order
            assertFalse(engine.evaluateMotionSampleForTest(29f, 0f, 0f, 23_000L))
            assertTrue(engine.evaluateMotionSampleForTest(-29f, 0f, 0f, 23_120L))

            assertTrue(engine.isShuffle.value)
            val secondOrder = engine.playbackQueue.value.map { it.id }
            assertEquals(tracks[0].id, secondOrder.first())
            assertEquals(tracks.map { it.id }.toSet(), secondOrder.toSet())
            assertNotEquals(firstOrder, secondOrder)

            // Disabling shake-to-shuffle prevents motion samples from triggering
            engine.toggleShakeToShuffle(false)
            assertFalse(engine.evaluateMotionSampleForTest(29f, 0f, 0f, 26_000L))
            assertFalse(engine.evaluateMotionSampleForTest(-29f, 0f, 0f, 26_120L))
        } finally {
            engine.release()
        }
    }

    @Test
    fun `settings screen renders motion shake to shuffle toggle and sensitivity selector`() {
        var shakeEnabled by mutableStateOf(true)
        var sensitivity by mutableStateOf(ShakeSensitivity.BALANCED)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    SettingsScreen(
                        settings = AudiophileSettings(
                            isShakeToShuffleEnabled = shakeEnabled,
                            shakeSensitivity = sensitivity
                        ),
                        isAccelerometerAvailable = true,
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {},
                        onToggleShakeToShuffle = { shakeEnabled = it },
                        onShakeSensitivityChange = { sensitivity = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("toggle_shake_to_shuffle")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertFalse(shakeEnabled)

        composeTestRule.onNodeWithTag("toggle_shake_to_shuffle").performClick()
        composeTestRule.waitForIdle()
        assertTrue(shakeEnabled)

        composeTestRule.onNodeWithTag("shake_sensitivity_light")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ShakeSensitivity.LIGHT, sensitivity)

        composeTestRule.onNodeWithTag("shake_sensitivity_firm")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ShakeSensitivity.FIRM, sensitivity)
    }

    @Test
    fun `direct wav pcm reader preserves native bit depth and sample rate across pcm float and extensible formats`() {
        val tempDir = File(context.cacheDir, "wav_reader_tests").apply { mkdirs() }
        try {
            data class WavSpec(
                val name: String,
                val formatCode: Int,
                val sampleRate: Int,
                val channels: Int,
                val bitsPerSample: Int,
                val expectedEncoding: Int,
                val expectedFloat: Boolean,
                val extensible: Boolean = false
            )

            val specs = listOf(
                WavSpec("pcm16_44k.wav", 1, 44100, 2, 16, AudioFormat.ENCODING_PCM_16BIT, false),
                WavSpec("pcm24_96k.wav", 1, 96000, 2, 24, AudioFormat.ENCODING_PCM_24BIT_PACKED, false),
                WavSpec("float32_192k.wav", 3, 192000, 2, 32, AudioFormat.ENCODING_PCM_FLOAT, true),
                WavSpec("extensible24_88k.wav", 0xFFFE, 88200, 2, 24, AudioFormat.ENCODING_PCM_24BIT_PACKED, false, extensible = true)
            )

            for (spec in specs) {
                val frameCount = spec.sampleRate / 10 // 100 ms
                val bytesPerSample = spec.bitsPerSample / 8
                val blockAlign = spec.channels * bytesPerSample
                val pcmDataSize = frameCount * blockAlign
                val junkPayload = ByteArray(10) { 0x4A } // Includes non-even test with JUNK chunk padding
                val fmtChunkSize = if (spec.extensible) 40 else 16
                val riffChunkSize = 4 + (8 + junkPayload.size) + (8 + fmtChunkSize) + (8 + pcmDataSize)

                val bb = ByteBuffer.allocate(8 + riffChunkSize).order(ByteOrder.LITTLE_ENDIAN)
                bb.put("RIFF".toByteArray(Charsets.US_ASCII))
                bb.putInt(riffChunkSize)
                bb.put("WAVE".toByteArray(Charsets.US_ASCII))

                // Preceding JUNK chunk to ensure parser skips arbitrary metadata chunks before fmt/data
                bb.put("JUNK".toByteArray(Charsets.US_ASCII))
                bb.putInt(junkPayload.size)
                bb.put(junkPayload)

                // fmt chunk
                bb.put("fmt ".toByteArray(Charsets.US_ASCII))
                bb.putInt(fmtChunkSize)
                bb.putShort(spec.formatCode.toShort())
                bb.putShort(spec.channels.toShort())
                bb.putInt(spec.sampleRate)
                bb.putInt(spec.sampleRate * blockAlign)
                bb.putShort(blockAlign.toShort())
                bb.putShort(spec.bitsPerSample.toShort())
                if (spec.extensible) {
                    bb.putShort(22.toShort()) // cbSize
                    bb.putShort(spec.bitsPerSample.toShort()) // validBitsPerSample
                    bb.putInt(0x03) // Stereo L/R mask
                    // KSDATAFORMAT_SUBTYPE_PCM GUID
                    bb.putInt(1)
                    bb.putShort(0)
                    bb.putShort(0x10)
                    bb.put(byteArrayOf(0x80.toByte(), 0x00, 0x00, 0xAA.toByte(), 0x00, 0x38, 0x9B.toByte(), 0x71))
                }

                // data chunk
                bb.put("data".toByteArray(Charsets.US_ASCII))
                bb.putInt(pcmDataSize)
                for (f in 0 until frameCount) {
                    repeat(spec.channels) { ch ->
                        when (spec.bitsPerSample) {
                            16 -> bb.putShort(((f * 13 + ch * 7) and 0x7FFF).toShort())
                            24 -> {
                                val v = (f * 101 + ch * 17)
                                bb.put((v and 0xFF).toByte())
                                bb.put(((v shr 8) and 0xFF).toByte())
                                bb.put(((v shr 16) and 0xFF).toByte())
                            }
                            32 -> bb.putFloat(sin(2.0 * PI * f / 128.0).toFloat())
                        }
                    }
                }

                val wavFile = File(tempDir, spec.name)
                wavFile.writeBytes(bb.array())

                val reader = DirectWavPcmReader.openFile(wavFile)
                assertNotNull("Expected DirectWavPcmReader to open ${spec.name}", reader)
                reader!!.use { r ->
                    assertEquals(spec.sampleRate, r.header.sampleRate)
                    assertEquals(spec.channels, r.header.channelCount)
                    assertEquals(spec.bitsPerSample, r.header.bitsPerSample)
                    assertEquals(spec.expectedFloat, r.header.isFloat)
                    assertEquals(spec.expectedEncoding, r.header.androidEncoding)
                    assertEquals(frameCount.toLong(), r.header.totalFrames)

                    val readBuf = ByteArray(4096)
                    var totalBytesRead = 0
                    while (true) {
                        val (n, _) = r.readFrames(readBuf)
                        if (n <= 0) break
                        assertEquals(0, n % r.header.blockAlign)
                        totalBytesRead += n
                    }
                    assertEquals(pcmDataSize, totalBytesRead)

                    // Verify frame-accurate seeking to 50 ms
                    val seekedUs = r.seekUs(50_000L)
                    assertTrue(seekedUs in 49_000L..51_000L)
                    val (afterSeekBytes, ptsAfterSeek) = r.readFrames(readBuf)
                    assertTrue(afterSeekBytes > 0)
                    assertEquals(seekedUs, ptsAfterSeek)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `ande benchmark engine produces genuine timing throughput and simultaneous dsp headroom metrics`() {
        val report = AndeBenchmarkEngine.runComprehensiveBenchmark(context)
        assertTrue(report.simdWallMs > 0.0)
        assertTrue(report.simdThroughputMbPerSec > 0.0)
        assertTrue(report.directWavWallMs > 0.0)
        assertTrue(report.directWavThroughputMbPerSec > 0.0)
        assertTrue(report.dspLoadWallMs > 0.0)
        assertTrue(report.dspRealtimeRatio > 0.0)
        assertEquals(0, report.dspBufferUnderruns)
        assertTrue(report.peakAllocatedBufferBytes > 0L)
    }

    @Test
    fun `information and support places integrated android ndk inside references and documentation without unbundled decoders`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    InformationAndSupportSection()
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("info_decoding_technologies_row").assertDoesNotExist()
        composeTestRule.onNodeWithTag("info_documentation_row")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("REFERENCES & DOCUMENTATION").assertIsDisplayed()
        composeTestRule.onNodeWithText("Integrated • v28.2.13676358")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("https://developer.android.com/ndk")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Symphonia").assertDoesNotExist()
    }
}
