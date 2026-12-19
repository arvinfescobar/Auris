package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

enum class GlossaryCategory(val code: String, val title: String) {
    AUDIO_ARCHITECTURE("A", "Audio Architecture"),
    PCM_SIGNAL_INTEGRITY("B", "PCM & Signal Integrity"),
    TRANSPORT_HARDWARE("C", "Audio Transport & Hardware"),
    DSP_PROCESSING("D", "DSP & Processing"),
    RUNTIME_PERFORMANCE("E", "Runtime & Performance")
}

data class AudioGlossaryEntry(
    val id: String,
    val category: GlossaryCategory,
    val term: String,
    val conciseDefinition: String,
    val technicalExplanation: String,
    val relationToCinencci: String
)

object AudioEngineeringGlossaryCatalog {
    val entries: List<AudioGlossaryEntry> by lazy {
        val raw = listOf(
            // A. Audio Architecture
            AudioGlossaryEntry(
                id = "aaudio",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AAudio",
                conciseDefinition = "Low-latency native Android C/C++ audio stream API introduced in Android 8.0.",
                technicalExplanation = "AAudio bypasses higher-level Java managed wrappers to write PCM frames directly into shared or exclusive ring buffers with predictable callback timing and performance mode hints (AAUDIO_PERFORMANCE_MODE_LOW_LATENCY).",
                relationToCinencci = "Cinencci implements a dedicated C++ AAudio engine (aaudio_jni.cpp) supporting both MMAP Exclusive and Shared streams, configurable performance profiles, and sample-accurate position reporting."
            ),
            AudioGlossaryEntry(
                id = "aaudio_mmap_exclusive",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AAudio MMAP Exclusive",
                conciseDefinition = "Direct kernel-to-DSP DMA memory mapping that eliminates Android AudioFlinger mixing.",
                technicalExplanation = "When supported by the device HAL, AAudio allocates an MMAP hardware buffer shared exclusively between the application process and the audio DSP/DAC driver, avoiding intermediate OS mixing threads and resampling.",
                relationToCinencci = "Cinencci requests AAUDIO_SHARING_MODE_EXCLUSIVE with MMAP enabled and verifies the actual granted stream policy and sharing mode in real time—never reporting EXCLUSIVE unless confirmed by the native AAudio stream."
            ),
            AudioGlossaryEntry(
                id = "audioflinger",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AudioFlinger",
                conciseDefinition = "Android's core system audio server responsible for mixing multiple audio streams.",
                technicalExplanation = "AudioFlinger receives streams from standard apps, mixes them together at a common system sample rate (typically 48 kHz), applies device-wide effects (equalizers, loudness limiters, spatializer), and forwards the composite buffer to the HAL.",
                relationToCinencci = "When MMAP Exclusive or Android 14+ USB Bit-Perfect routing is unavailable, Cinencci falls back cleanly to Shared/Standard mixing and transparently reflects the true path in the signal badge and Capabilities Inspector."
            ),
            AudioGlossaryEntry(
                id = "audiomixerattributes",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AudioMixerAttributes",
                conciseDefinition = "Android 14+ (API 34) API enabling bit-perfect USB DAC mixer negotiation.",
                technicalExplanation = "Allows apps to request MIXER_BEHAVIOR_BIT_PERFECT for a specific USB AudioDeviceInfo and AudioFormat via AudioManager.setPreferredMixerAttributes, instructing the Android mixer to skip volume attenuation, mixing, and DSP on that route.",
                relationToCinencci = "Cinencci queries supported mixer configurations and registers active mixer attribute listeners on Android 14+ to verify genuine hardware BIT_PERFECT USB DAC routing without guesswork."
            ),
            AudioGlossaryEntry(
                id = "audiotrack",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AudioTrack",
                conciseDefinition = "Android SDK PCM streaming API supporting managed, direct, and hardware offload paths.",
                technicalExplanation = "Provides low-level Java/Kotlin playback using native sample rates, 16-bit, 24-bit, 32-bit integer or IEEE float encodings, performance mode flags, and direct hardware buffer sizing.",
                relationToCinencci = "Used in Cinencci as the AudioTrack Direct / Offload output engine and as the verified Android 14+ USB Bit-Perfect transport when Direct HAL or MMAP Exclusive is not active."
            ),
            AudioGlossaryEntry(
                id = "audiotrack_direct_offload",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "AudioTrack Direct / Offload",
                conciseDefinition = "Direct hardware PCM routing option that lowers CPU overhead and supports native sample rates.",
                technicalExplanation = "Routes uncompressed or direct PCM output with reduced mixer intervention on compatible HAL routes, allowing sample-rate switching and improved power efficiency compared to standard software mixing.",
                relationToCinencci = "Selectable in Cinencci Engine under Output Engine ('AudioTrack Direct Offload') and audited against actual hardware sample rates and encodings."
            ),
            AudioGlossaryEntry(
                id = "hal",
                category = GlossaryCategory.AUDIO_ARCHITECTURE,
                term = "HAL (Hardware Abstraction Layer)",
                conciseDefinition = "Vendor boundary translating Android audio commands into chipset and codec driver calls.",
                technicalExplanation = "Audio HAL implementations define whether fast MMAP tunnels, RAW PCM, direct sample rates (e.g., 88.2/96/192 kHz), or USB bit-perfect endpoints actually exist on a specific phone or tablet.",
                relationToCinencci = "Cinencci never overrides or fakes HAL status: Engine Truth Audit separates user-requested flags from actual verified HAL stream attributes."
            ),

            // B. PCM & Signal Integrity
            AudioGlossaryEntry(
                id = "bit_depth",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Bit Depth",
                conciseDefinition = "Number of bits used to represent each PCM sample's amplitude precision.",
                technicalExplanation = "16-bit PCM offers ~96 dB theoretical dynamic range (144 dB for 24-bit; virtually unlimited floating-point headroom for 32-bit float/64-bit internal processing). Higher internal bit depth avoids cumulative rounding noise during DSP.",
                relationToCinencci = "Cinencci decodes 16/24/32-bit PCM cleanly, processes active Studio DSP and Cinencci Sound at 64-bit double precision, and selects output encodings (INT16, INT24, INT32, FLOAT) supported by the active hardware route."
            ),
            AudioGlossaryEntry(
                id = "bit_perfect",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Bit-Perfect Output",
                conciseDefinition = "Delivery of audio samples from file to DAC without alteration, resampling, or DSP.",
                technicalExplanation = "Every bit of decoded PCM arrives at the DAC unchanged at its native sample rate and bit depth—zero OS software volume scaling, mixing, spatializing, or sample rate conversion.",
                relationToCinencci = "Requires Direct PCM enabled, Studio DSP / Cinencci Sound bypassed, and either a verified Android 14+ USB BIT_PERFECT / libusb path or verified Direct HAL exclusive path matching the track's native format."
            ),
            AudioGlossaryEntry(
                id = "clipping",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Clipping",
                conciseDefinition = "Waveform distortion occurring when sample peaks exceed 0.0 dBFS digital maximum.",
                technicalExplanation = "Boosted EQ bands, harmonics, convolution peaks, or inter-sample overs exceeding +/-1.0 normalized amplitude get hard-truncated, introducing harsh odd-order harmonic distortion.",
                relationToCinencci = "Cinencci measures real-time sample and true-peak overs in both the DSP processor and the Now Playing Volume Pop-up (turning red on clip) and provides Anti-Clipping Guard headroom reduction."
            ),
            AudioGlossaryEntry(
                id = "dbfs",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "dBFS (Decibels Full Scale)",
                conciseDefinition = "Digital amplitude scale where 0.0 dBFS is the highest unclipped representable signal.",
                technicalExplanation = "All digital signals sit at or below 0.0 dBFS during final integer conversion. Attenuation moves downward into negative dBFS (e.g., -6.0 dBFS halves peak amplitude).",
                relationToCinencci = "Cinencci displays analog volume attenuation in dBFS, measures true-peak levels in dBFS, and maintains 0.0 dBFS unity gain when Digital Volume Bypass is active."
            ),
            AudioGlossaryEntry(
                id = "direct_pcm",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Direct PCM Mode",
                conciseDefinition = "Cinencci transport preference that requests unmodified native-rate PCM hardware routing.",
                technicalExplanation = "Attempts to bypass software resampling and system DSP when the active audio device supports the track's exact sample rate and PCM encoding natively.",
                relationToCinencci = "Configurable in Engine ('Direct PCM Mode'); automatically falls back safely when DSP is active or hardware requires sample-rate matching."
            ),
            AudioGlossaryEntry(
                id = "dsd_playback_engine",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "DSD Playback Engine",
                conciseDefinition = "1-bit Direct Stream Digital (.dsf / .dff) decoding with Auto, Native DSD, DoP v1.1, and +6 dB PCM decimation modes.",
                technicalExplanation = "Purpose: Play DSD64/128/256 masters faithfully according to the active DAC's capabilities. Operation: Reads DSF (LSB-first) and DFF (MSB-first) bitstreams and selects either raw Native DSD over a capable USB DAC, DoP v1.1 (DSD packed into 24-bit PCM frames with alternating 0x05/0xFA markers), or multi-stage +6 dB calibrated DSD-to-PCM decimation. Technical behavior: Auto mode picks Native DSD or DoP on verified direct USB routes and safely falls back to PCM decimation when DSP, Bluetooth, or internal speakers are active. Limitations: Native DSD and DoP cannot pass through software EQ, spatial audio, or digital volume scaling; altering digital gain on a DoP stream corrupts the marker bytes and causes noise bursts, so volume must stay locked at 0.0 dBFS.",
                relationToCinencci = "Configured in Engine under DSD Playback Engine (Auto, Native DSD, DoP, or DSD-to-PCM), transparently reflected in Engine Truth Audit."
            ),
            AudioGlossaryEntry(
                id = "dynamic_range",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Dynamic Range (DR)",
                conciseDefinition = "Difference between a recording's loudest peak passages and average loudness level.",
                technicalExplanation = "Measured using the TT Dynamic Range crest-factor methodology: audio is split into overlapping/contiguous 3-second PCM blocks, comparing the 2nd-highest block peak against the RMS energy of the top 20% loudest blocks—never inferred from bit depth, sample rate, codec, or file size.",
                relationToCinencci = "Cinencci first reads recognized embedded DR metadata tags (FLAC/Vorbis, ID3v2 TXXX, MP4) when present, otherwise computes DR offline from decoded PCM audio without touching live playback, or reports Unavailable until verified."
            ),
            AudioGlossaryEntry(
                id = "gapless_playback",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Gapless Playback",
                conciseDefinition = "Seamless sample-continuous transition between adjacent album tracks without silence gaps.",
                technicalExplanation = "Live albums, classical suites, and concept records split seamlessly across file boundaries require pre-decoding the upcoming track and stripping encoder padding/pre-skip cleanly.",
                relationToCinencci = "When enabled in Engine, Cinencci pre-queues and feeds the next stream into the continuous playback loop without tearing down the active audio sink."
            ),
            AudioGlossaryEntry(
                id = "linear_raw_pcm",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Linear PCM / RAW PCM",
                conciseDefinition = "Uncompressed pulse-code modulation samples representing instantaneous audio pressure levels.",
                technicalExplanation = "RAW PCM prioritizes uncompressed integer/float frames directly on low-latency FAST/RAW HAL paths while requesting OS spatializer and system effect bypass without falsely claiming exclusive DAC ownership.",
                relationToCinencci = "Can be enabled independently or alongside Direct PCM Mode in Cinencci Engine to optimize shared, AudioTrack, Bluetooth, or USB routes."
            ),
            AudioGlossaryEntry(
                id = "resampling",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Resampling / SRC",
                conciseDefinition = "Mathematical conversion of audio from one sample rate to another (e.g., 44.1 kHz to 48 kHz).",
                technicalExplanation = "Hardware clocks that only accept fixed rates (such as 48 kHz internal phone speakers or certain Bluetooth links) require SRC interpolation, which must use clean anti-imaging filtering to avoid aliasing.",
                relationToCinencci = "Cinencci preserves native track sample rates whenever supported by the sink (especially USB DACs) and only adapts rates cleanly when required by hardware constraints or FIR alignment."
            ),
            AudioGlossaryEntry(
                id = "sample_rate",
                category = GlossaryCategory.PCM_SIGNAL_INTEGRITY,
                term = "Sample Rate",
                conciseDefinition = "Number of amplitude snapshots captured per second (Hz or kHz).",
                technicalExplanation = "By the Nyquist theorem, a sample rate f_s captures frequencies up to f_s / 2 (e.g., 44.1 kHz covers >20 kHz audible range, while 96 kHz / 192 kHz extend ultrasonic bandwidth and allow gentler anti-aliasing filters).",
                relationToCinencci = "Cinencci tracks source vs. hardware negotiated sample rates up to 384/768 kHz and displays actual active output sample rates in Engine Diagnostics."
            ),

            // C. Audio Transport & Hardware
            AudioGlossaryEntry(
                id = "adaptive_dma",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Adaptive DMA Buffer Size",
                conciseDefinition = "Dynamic ring-buffer scaling that adjusts hardware frame count based on route and CPU load.",
                technicalExplanation = "Different outputs (USB DAC, Bluetooth A2DP, wired jack, MMAP vs. Shared) and heavy FIR/spatial loads have vastly different scheduling margins. Adaptive scaling raises DMA frames when needed to eliminate clicks without manual guesswork.",
                relationToCinencci = "Enabled in Engine; dynamically computes safe DMA burst frames while respecting the user's selected Latency Profile as a minimum baseline."
            ),
            AudioGlossaryEntry(
                id = "digital_volume_bypass",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Android Digital Volume Bypass",
                conciseDefinition = "Locks digital PCM output gain at 0.0 dBFS unity for downstream analog or DAC amplification.",
                technicalExplanation = "Digital volume attenuation reduces effective bit depth at low listening levels. Locking 0.0 dBFS preserves full source resolution into external headphone amplifiers or hardware USB DAC volume controls.",
                relationToCinencci = "Available in Engine and verified per route in AudioEngine; disables software digital scaling when hardware control is intended."
            ),
            AudioGlossaryEntry(
                id = "mixer_effects_bypass",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Android Mixer & Effects Bypass",
                conciseDefinition = "Requests disabling device-level sound enhancers, Dolby/spatializer, and OEM normalizers.",
                technicalExplanation = "Sets stream bypass flags (such as OS Spatializer exemption and non-effect audio attributes) so system OEM equalizers or aggressive DRC limiters do not color Cinencci's clean output.",
                relationToCinencci = "Controlled via 'Bypass Android Mixer & Effects' in Cinencci Engine."
            ),
            AudioGlossaryEntry(
                id = "audio_routing_preferences",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Audio Routing Preferences",
                conciseDefinition = "Preferred output policy deciding how Cinencci prioritizes USB DACs, wired analog jacks, and internal speakers.",
                technicalExplanation = "Purpose: Provide deterministic output selection when multiple audio sinks are connected simultaneously. Operation: Supports Automatic (follows Android's highest-priority active route), USB DAC, Wired Analog (3.5 mm / line-out), and Internal Speaker modes. Technical behavior: Updates AudioEngine's preferred sink filter and refreshes route diagnostics while debouncing rapid hotplug events. Limitations: Android OS audio policy can still preempt routing for active phone calls, Bluetooth SCO, or disconnected hardware, so preferences act as priority guidance rather than a kernel lock.",
                relationToCinencci = "Selectable in Engine under Audio Routing Preferences and cross-checked live against Android AudioDeviceInfo."
            ),
            AudioGlossaryEntry(
                id = "audio_transport_transfer_engine",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Audio Transport and Transfer Engine",
                conciseDefinition = "Core output transport layer and optional userspace transfer scheduler feeding decoded audio to the active hardware sink.",
                technicalExplanation = "Purpose: Deliver glitch-free audio across internal speakers, wired outputs, Bluetooth sinks, and external USB DACs while honoring the lowest-overhead path the device supports. Operation: Lets you choose among five output transports (AAudio MMAP Exclusive, AudioTrack Direct/Offload, Bluetooth Sink, USB DAC Native, and Generic USB libusb) and optionally enable the Transfer Engine (Adaptive, Low-Jitter Ring, or Direct Burst). Technical behavior: Verifies actual granted sharing modes, sample rates, and Android 14+ AudioMixerAttributes rather than trusting requested flags. Limitations: MMAP Exclusive, native sample-rate switching, and USB bit-perfect mixer modes depend on vendor HAL and USB descriptor support; unsupported transports fall back safely to shared or AudioTrack mixing.",
                relationToCinencci = "Configured in Engine under Audio Transport & Transfer Engine; Engine Truth Audit distinguishes every requested flag from the verified runtime HAL state."
            ),
            AudioGlossaryEntry(
                id = "stream_lockdown",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Cinencci Stream Lockdown",
                conciseDefinition = "Priority Do Not Disturb playback protection that prevents notification ducks and interruptions.",
                technicalExplanation = "Acquires exclusive AUDIOFOCUS_GAIN and activates Priority DND (explicitly allowing media and optionally silencing alarms) during active exclusive playback, restoring your prior DND state when paused or stopped.",
                relationToCinencci = "Managed safely in Cinencci Engine with explicit Notification Policy permission verification."
            ),
            AudioGlossaryEntry(
                id = "bluetooth_a2dp",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Bluetooth A2DP & Codecs",
                conciseDefinition = "Wireless stereo audio profile carrying SBC, AAC, aptX, aptX HD, or LDAC bitstreams.",
                technicalExplanation = "Bluetooth compresses PCM over wireless RF using a negotiated codec configuration (bit depth, sample rate, and bitrate) between phone and headphones.",
                relationToCinencci = "Cinencci inspects real negotiated Bluetooth A2DP codec telemetry, applies conservative adaptive DMA buffers for RF jitter resilience, and exposes dedicated Bluetooth sink status in Engine."
            ),
            AudioGlossaryEntry(
                id = "dac",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "DAC (Digital-to-Analog Converter)",
                conciseDefinition = "Hardware silicon translating discrete digital PCM numbers into continuous analog voltage.",
                technicalExplanation = "Quality depends on clock precision (low jitter), reconstruction filtering, channel separation, and analog output stage linearity.",
                relationToCinencci = "Cinencci supports both internal phone/tablet DACs and external USB-C DACs/dongles with full capability inspection."
            ),
            AudioGlossaryEntry(
                id = "dma_ring_buffer",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "DMA Ring Buffer",
                conciseDefinition = "Circular hardware memory queue bridging decoded audio frames to the DAC clock.",
                technicalExplanation = "The audio thread writes ahead into the ring buffer while DMA hardware reads out at fixed clock intervals. Smaller buffers reduce latency; larger buffers absorb background CPU spikes.",
                relationToCinencci = "Configurable across 10 Latency Profiles from 64 frames (~1.3 ms) up to 32,768 frames (~682.7 ms) in Cinencci Engine."
            ),
            AudioGlossaryEntry(
                id = "buffer_underrun",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "Buffer Underrun (XRun)",
                conciseDefinition = "Audible click or dropout caused when the audio thread fails to refill the DMA buffer in time.",
                technicalExplanation = "Occurs if decoding, convolution, or OS background scheduling stalls longer than the buffer headroom allows before the DAC reaches the end of queued samples.",
                relationToCinencci = "Tracked in real time by Cinencci (shown in FIR Engine Status and ANDE Benchmark diagnostics) and mitigated by Adaptive DMA Buffer scaling."
            ),
            AudioGlossaryEntry(
                id = "usb_uac",
                category = GlossaryCategory.TRANSPORT_HARDWARE,
                term = "USB Audio Class (UAC 1.0/2.0/3.0)",
                conciseDefinition = "Standard USB protocol governing external DAC sample rates, bit depths, and clock sync.",
                technicalExplanation = "Asynchronous UAC 2.0/3.0 interfaces let the external DAC's precision master oscillator pace incoming audio packets from the Android host, overcoming phone clock jitter and supporting 192–768 kHz PCM plus DoP/DSD.",
                relationToCinencci = "Cinencci reads USB host descriptors alongside AudioDeviceInfo and Android 14+ AudioMixerAttributes, and supports userspace libusb UAC direct transport when needed."
            ),

            // D. DSP & Processing
            AudioGlossaryEntry(
                id = "dsp_64bit",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "64-bit Double-Precision DSP",
                conciseDefinition = "IEEE-754 double-precision (64-bit) floating-point filter math eliminating truncation distortion.",
                technicalExplanation = "Low-frequency biquad IIR filters and steep EQ coefficients suffer precision loss at 32-bit float due to narrow pole placement near DC. Computing filter states in 64-bit Double preserves transparent phase and noise floor below -300 dB.",
                relationToCinencci = "Core math foundation of Cinencci's Studio DSP pipeline (`DspProcessor.kt`) and Cinencci Sound (ASCA), running Parametric EQ, Crossfeed, Harmonic Saturation, Dynamics, and Stereo Width at 64-bit internal precision."
            ),
            AudioGlossaryEntry(
                id = "adaptive_noise_shaping",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Adaptive Noise Shaping",
                conciseDefinition = "Optional quantization dither and error-feedback noise shaping applied solely during bit-depth reduction or DSD-to-PCM decimation.",
                technicalExplanation = "Purpose: Replace harmonic truncation distortion with a smooth, perceptually quieter noise floor when reducing word length (for example, 64-bit internal DSP or DSD decimation down to 16/24-bit integer PCM). Operation: Offers Off (plain rounding/dither), Moderate (TPDF dither with 2nd-order error feedback), and Psychoacoustic (F-weighted curve shifting quantization energy away from sensitive 1–5 kHz hearing bands into upper frequencies). Technical behavior: Engages strictly during word-length reduction or DSD-to-PCM conversion; automatically bypassed for unmodified native PCM and Native DSD/DoP streams. Limitations: Aggressive high-frequency shaping raises ultrasonic energy above 20 kHz, which can stress poorly filtered amps or trigger warnings on certain routes if pushed too hard.",
                relationToCinencci = "Selectable in Engine under Adaptive Noise Shaping with real-time engagement warnings when hardware routes disallow shaping or when ultrasonic energy risks clipping."
            ),
            AudioGlossaryEntry(
                id = "ambisonics",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Ambisonics (ACN / SN3D)",
                conciseDefinition = "Full-sphere 3D soundfield representation encoded via spherical harmonic components.",
                technicalExplanation = "Represents directional pressure and velocity fields across orders (1st–3rd order) using ACN channel ordering and SN3D normalization so an entire 3D acoustic scene can be rotated continuously before binaural decoding.",
                relationToCinencci = "Implemented natively in C++ (`CinencciSpatialEngine.cpp`) using SAF spherical harmonics, supporting 1st–3rd order decoding, ACN/FuMa, SN3D/N3D, and scene Yaw/Pitch rotation."
            ),
            AudioGlossaryEntry(
                id = "anti_clipping_guard",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Anti-Clipping Guard",
                conciseDefinition = "Automatic headroom protection that detects digital clipping and scales playback cleanly.",
                technicalExplanation = "Monitors decoded/processed signal peaks per track playback and smoothly steps attenuation down when clipping occurs instead of pumping gain up and down mid-phrase.",
                relationToCinencci = "Integrated both into Studio DSP true-peak protection and the Now Playing vertical Volume Pop-up Anti-Clipping Guard toggle."
            ),
            AudioGlossaryEntry(
                id = "cinencci_sound_profile",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Cinencci Sound (ASCA)",
                conciseDefinition = "Single-tap content-adaptive spectral correction algorithm (ASCA) in IEEE-754 64-bit precision.",
                technicalExplanation = "Continuously analyzes incoming music off the audio callback via lock-free multiresolution STFT and 24-band Glasberg-Moore ERB auditory modeling, evaluating simultaneous masking, temporal pre/post-masking transient preservation, narrowband sibilance (5–9.8 kHz), upper-mid harshness resonances (2–5.4 kHz), and broad spectral separation to drive smoothly slewed 64-bit dynamic TDF-II parametric filters without static coloration or compressor pumping.",
                relationToCinencci = "Appears as a single-tap toggle in Now Playing when wired headphones, USB DAC, or Bluetooth output is connected; coexists with PEQ, FIR Convolution, and SAF Spatial while leaving native sample rates untouched and bypassing bit-perfect flags cleanly while active."
            ),
            AudioGlossaryEntry(
                id = "binaural_rendering",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Binaural Rendering",
                conciseDefinition = "Headphone spatialization using human ear acoustic cues to localize sounds in 3D space.",
                technicalExplanation = "Convolves audio sources with left/right ear directional impulse responses incorporating Interaural Time Differences (ITD), Interaural Level Differences (ILD), and pinna spectral notches.",
                relationToCinencci = "Drives Cinencci's native C++ SAF Binaural 3D, Virtual Speaker, Surround, and SOFA HRTF spatial rendering modes."
            ),
            AudioGlossaryEntry(
                id = "crossfeed",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Crossfeed",
                conciseDefinition = "Subtle delayed, low-pass filtered L/R bleed reducing exaggerated headphone stereo fatigue.",
                technicalExplanation = "On physical speakers, your right ear hears the left speaker slightly delayed (~220–300 us) and shadowed by your head above ~700 Hz. Crossfeed restores this natural acoustic cue on headphones.",
                relationToCinencci = "Dedicated stage inside Cinencci Acoustics (`CrossfeedConfig`) with adjustable blend amount and head-shadow cutoff frequency."
            ),
            AudioGlossaryEntry(
                id = "fdn_room_acoustics",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "FDN Room Acoustics",
                conciseDefinition = "Feedback Delay Network reverberator synthesizing realistic early reflections and room decay.",
                technicalExplanation = "Combines discrete early-reflection taps with an orthogonal multi-delay feedback matrix to create diffuse, metallic-free room ambience parameterized by size and RT60.",
                relationToCinencci = "Executed in C++ inside `CinencciSpatialEngine.cpp` to place virtual speakers or binaural sources in a natural listening room."
            ),
            AudioGlossaryEntry(
                id = "fir_convolution",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "FIR Filter / Convolution",
                conciseDefinition = "Finite Impulse Response filtering capable of arbitrary magnitude and phase responses.",
                technicalExplanation = "Convolves incoming PCM audio with a measured or synthesized impulse response (.wav IR or built-in calibration profile), enabling linear-phase room correction, headphone target curves, and speaker modeling.",
                relationToCinencci = "Powered by `FirImpulseEngine` and partitioned FFT overlap-add convolution with adaptive CPU-calibrated tap budgets and custom .WAV IR import."
            ),
            AudioGlossaryEntry(
                id = "head_tracking_3dof",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Head Tracking (3-DOF)",
                conciseDefinition = "Real-time yaw, pitch, and roll head orientation anchoring virtual sources in physical space.",
                technicalExplanation = "Samples device IMU rotation vectors during playback and rotates spatial rendering coordinates oppositely to listener head motion so virtual speakers stay anchored in front of you.",
                relationToCinencci = "Uses Android's `TYPE_ROTATION_VECTOR` sensor locally in memory with instant Recenter support and automatic release when playback pauses."
            ),
            AudioGlossaryEntry(
                id = "hrir_hrtf",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "HRIR / HRTF",
                conciseDefinition = "Head-Related Impulse Response / Transfer Function describing ear pinna, head, and torso filtering.",
                technicalExplanation = "Time-domain HRIR (or frequency-domain HRTF) pairs measured around a human head or dummy torso capture directional filtering across azimuth and elevation.",
                relationToCinencci = "Cinencci bundles the KEMAR minimal-phase HRIR dataset natively and supports importing custom measured `.sofa` HRTF files."
            ),
            AudioGlossaryEntry(
                id = "parametric_eq",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Parametric Equalizer (PEQ)",
                conciseDefinition = "Precision multi-band equalizer with independent frequency, gain, Q-factor, and filter slope control.",
                technicalExplanation = "Unlike fixed graphic EQs, parametric biquad filters target exact acoustic resonances or headphone dips (peaking, low/high shelf) without disturbing neighboring octaves.",
                relationToCinencci = "Cinencci provides a 10-band 64-bit Parametric EQ stage with real-time frequency response visualization and custom preset persistence."
            ),
            AudioGlossaryEntry(
                id = "sofa_format",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "SOFA (AES69 Standard)",
                conciseDefinition = "Spatially Oriented Format for Acoustics standardizing HDF5/NetCDF-4 HRTF & directivity files.",
                technicalExplanation = "Stores multi-direction impulse responses (`Data.IR`), source positions (`SourcePosition`), receiver geometry (`R=1` or `R=2`), and sample rate metadata inside structured HDF5 datasets.",
                relationToCinencci = "Cinencci includes a dedicated native C++ `.sofa` loader (`CinencciSofaReader.cpp` / `libmysofa` / `zlib`) plus a standalone SOFA spatial mode in Acoustics."
            ),
            AudioGlossaryEntry(
                id = "saf",
                category = GlossaryCategory.DSP_PROCESSING,
                term = "Spatial Audio Framework (SAF)",
                conciseDefinition = "Open-source C/C++ spatial audio engineering library powering Cinencci's native 3D DSP core.",
                technicalExplanation = "Provides vectorized spherical harmonic transforms, VBAP/AllRAD speaker panning, binaural SH/HRIR decoding, Eigen linear algebra, and KissFFT frequency transforms.",
                relationToCinencci = "Compiled natively in Cinencci NDK (`SAF v1.3.4`) alongside Eigen 3.4.0, libmysofa, zlib, and KissFFT."
            ),

            // E. Runtime & Performance
            AudioGlossaryEntry(
                id = "adaptive_convolver_bench",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Adaptive Convolver Benchmarking",
                conciseDefinition = "Automated CPU & memory calibration determining safe maximum FIR tap length for your device.",
                technicalExplanation = "Benchmarks partitioned convolution throughput against CPU core count and free memory so high-tap FIR filters run without inducing buffer underruns on mid-range hardware.",
                relationToCinencci = "Results appear under 'FIR CONVOLUTION ENGINE STATUS' in Cinencci Engine and can be re-evaluated manually."
            ),
            AudioGlossaryEntry(
                id = "ande",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "ANDE (Cinencci Native Decode Engine)",
                conciseDefinition = "Cinencci's native C++17 / ARM64 NEON audio decoding and direct PCM/DSD streaming pipeline.",
                technicalExplanation = "Combines direct `pread()` zero-overhead RIFF/RF64 WAV and AIFF streaming, native FLAC/ALAC/DSD decoding, `libmediandk` codec workers, and ARM64 NEON SIMD PCM kernels to minimize allocations and jitter during playback.",
                relationToCinencci = "Powers Cinencci's playback engine and includes an interactive on-device throughput & 96 kHz simultaneous DSP benchmark in Engine."
            ),
            AudioGlossaryEntry(
                id = "arm64_neon",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "ARM64 NEON SIMD",
                conciseDefinition = "128-bit Advanced SIMD vector instructions accelerating PCM format packing and DSP math.",
                technicalExplanation = "Processes four 32-bit integers/floats or two 64-bit doubles simultaneously in CPU vector registers (`<arm_neon.h>`), slashing PCM conversion and FIR inner-loop CPU cycles.",
                relationToCinencci = "Compiled into Cinencci's native C++ library for PCM packing, RMS/peak metering, gain ramping, and convolution inner loops."
            ),
            AudioGlossaryEntry(
                id = "library_startup_scanner",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Library and Startup Scanner",
                conciseDefinition = "4-stage hybrid MediaStore and filesystem/SAF indexer with optional once-per-launch cold-boot scanning.",
                technicalExplanation = "Purpose: Discover local music fast while preserving accurate codec, bitrate, sample-rate, and album metadata across internal storage and SD cards. Operation: Runs a MediaStore-first query enriched by targeted filesystem/SAF folder checks (supporting user-picked SAF folders) and executes optional cold-boot scans at most once per app launch. Technical behavior: Caches verified metadata in the local Room database to avoid re-parsing unchanged files on every start and skips Internal Storage Downloads unless explicitly added via folder selection. Limitations: Scoped Storage permissions on modern Android limit direct filesystem traversal outside approved directories, so SAF folder access or MediaStore indexing is required for external locations.",
                relationToCinencci = "Managed in Engine under Library & Startup Scanner with an Auto-Scan on Launch toggle and manual cache/scan controls in Library."
            ),
            AudioGlossaryEntry(
                id = "local_backup_restore",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Local Backup & Restore",
                conciseDefinition = "Portable JSON export and import for Engine settings, DSP presets, playlists, and radio favorites.",
                technicalExplanation = "Purpose: Safeguard user configuration and curated collections locally without cloud accounts or telemetry. Operation: Uses Android's zero-permission Storage Access Framework CreateDocument and OpenDocument pickers to serialize and validate a versioned JSON archive. Technical behavior: Restores Engine preferences, Studio DSP custom presets, playlists, and saved radio stations atomically with schema validation. Limitations: Audio media files and embedded album art are not copied inside the backup JSON; playlists re-link to local tracks by URI/path on the target device.",
                relationToCinencci = "Available directly in Engine under Backup & Restore with instant status feedback."
            ),
            AudioGlossaryEntry(
                id = "mediacodec_libmediandk",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "MediaCodec / libmediandk",
                conciseDefinition = "Android hardware/platform decoder framework invoked natively for MP3, AAC, Vorbis, and Opus.",
                technicalExplanation = "Executes native C/C++ extractor and codec loops via `AMediaCodec` and `AMediaExtractor` to decode compressed bitstreams cleanly to linear PCM without Java GC pressure.",
                relationToCinencci = "Handles compressed formats inside ANDE while uncompressed RIFF/WAVE, AIFF, FLAC, ALAC, and DSD streams run directly via Cinencci's native C++ decoders."
            ),
            AudioGlossaryEntry(
                id = "partitioned_convolution",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Partitioned Convolution",
                conciseDefinition = "FFT block-partitioning method that keeps long FIR filters low-latency and CPU-efficient.",
                technicalExplanation = "Splits a multi-thousand-tap impulse response into uniform FFT segments via KissFFT overlap-add, performing frequency-domain multiplication instead of O(N^2) time-domain MACs.",
                relationToCinencci = "Used by Cinencci's native FIR Convolution engine while Cinencci Sound (ASCA) performs lock-free dual-resolution STFT analysis off-thread to drive 64-bit dynamic parametric IIR stages."
            ),
            AudioGlossaryEntry(
                id = "raw_cover_art_mode",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Raw Cover Art Mode",
                conciseDefinition = "Uncompressed high-resolution album artwork decoding path gated by hardware display capabilities.",
                technicalExplanation = "Purpose: Preserve sharp typography, grain, and wide-gamut color detail on flagship OLED/QHD+ displays instead of downsampling or aggressively compressing covers. Operation: Evaluates the device's physical resolution, RAM budget, and display color gamut before unlocking full-resolution ARGB_8888 decoding when enabled. Technical behavior: Disables intermediate thumbnail downscaling for primary Now Playing artwork when hardware supports it; automatically stays locked or falls back safely on memory-constrained devices. Limitations: Increases RAM/VRAM footprint per displayed cover and can marginally raise decode time on large embedded PNG/JPEG artwork (>4000 px).",
                relationToCinencci = "Toggleable in Engine under Appearance & Engine Theme with automatic hardware capability status feedback."
            ),
            AudioGlossaryEntry(
                id = "simple_listening_mode",
                category = GlossaryCategory.RUNTIME_PERFORMANCE,
                term = "Simple Listening Mode",
                conciseDefinition = "Streamlined interface preset that hides advanced studio telemetry for distraction-free playback.",
                technicalExplanation = "Purpose: Reduce visual density when you only want clean browsing, album artwork, and essential transport controls. Operation: Switches secondary studio readouts and dense diagnostic badges off while leaving the underlying audio engine, DSP state, and library intact. Limitations: Advanced diagnostics and manual tuning controls remain accessible immediately from Engine or by turning Simple Listening Mode off.",
                relationToCinencci = "Toggleable inside Engine under Appearance & Engine Theme without resetting any DSP or transport settings."
            )
        )
        raw.sortedWith(compareBy<AudioGlossaryEntry> { it.category.code }.thenBy { it.term.lowercase() })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioEngineeringGlossarySheet(
    onDismiss: () -> Unit,
    initialEntryId: String? = null
) {
    val palette = CinencciColors
    val typeMetrics = rememberEngineTypeMetrics()
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<GlossaryCategory?>(null) }
    var expandedIds by remember(initialEntryId) {
        mutableStateOf(if (initialEntryId != null) setOf(initialEntryId) else emptySet())
    }
    val listState = rememberLazyListState()

    val filteredEntries = remember(searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        AudioEngineeringGlossaryCatalog.entries.filter { entry ->
            val categoryMatch = selectedCategory == null || entry.category == selectedCategory
            val queryMatch = q.isEmpty() ||
                entry.term.lowercase().contains(q) ||
                entry.conciseDefinition.lowercase().contains(q) ||
                entry.technicalExplanation.lowercase().contains(q) ||
                entry.relationToCinencci.lowercase().contains(q)
            categoryMatch && queryMatch
        }
    }

    val groupedListItems = remember(filteredEntries) {
        buildList {
            GlossaryCategory.entries.forEach { category ->
                val catEntries = filteredEntries
                    .filter { it.category == category }
                    .sortedBy { it.term.lowercase() }
                if (catEntries.isNotEmpty()) {
                    add(GlossaryListItem.CategoryHeader(category))
                    catEntries.forEach { add(GlossaryListItem.EntryItem(it)) }
                }
            }
        }
    }

    LaunchedEffect(initialEntryId, groupedListItems) {
        if (initialEntryId != null) {
            val targetIdx = groupedListItems.indexOfFirst {
                it is GlossaryListItem.EntryItem && it.entry.id == initialEntryId
            }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("audio_glossary_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = typeMetrics.cardPaddingHorizontal, vertical = 14.dp)
        ) {
            // Top bar with icon-free typographic Back / Close controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "AUDIO ENGINEERING GLOSSARY",
                        color = palette.electricCyan,
                        fontSize = typeMetrics.sectionTitleSize,
                        lineHeight = typeMetrics.sectionTitleLineHeight,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.9.sp
                    )
                    Text(
                        text = "${filteredEntries.size} verified Cinencci engineering terms",
                        color = palette.textTertiary,
                        fontSize = typeMetrics.metaSize,
                        lineHeight = typeMetrics.metaLineHeight,
                        fontFamily = PlusJakartaSans
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("glossary_close_button")
                ) {
                    Text(
                        text = "Close",
                        color = palette.electricCyan,
                        fontSize = typeMetrics.actionLabelSize,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Search terms, ASCA, DSP, AAudio, DSD...",
                        color = palette.textTertiary,
                        fontSize = typeMetrics.bodySize,
                        fontFamily = PlusJakartaSans
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        TextButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("glossary_clear_search_button")
                        ) {
                            Text(
                                text = "Clear",
                                color = palette.textSecondary,
                                fontSize = typeMetrics.metaSize,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.electricCyan,
                    unfocusedBorderColor = palette.glassBorder,
                    focusedContainerColor = palette.secondarySurface,
                    unfocusedContainerColor = palette.secondarySurface,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    cursorColor = palette.electricCyan
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("glossary_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Category Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GlossaryCategoryChip(
                    label = "All",
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    testTag = "glossary_cat_all"
                )
                GlossaryCategory.entries.forEach { cat ->
                    GlossaryCategoryChip(
                        label = "${cat.code}. ${cat.title}",
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        testTag = "glossary_cat_${cat.code.lowercase()}"
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = palette.glassBorder)

            if (groupedListItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No matching engineering terms found.",
                        color = palette.textSecondary,
                        fontSize = typeMetrics.bodySize,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .testTag("glossary_entries_list")
                ) {
                    itemsIndexed(
                        items = groupedListItems,
                        key = { _, item ->
                            when (item) {
                                is GlossaryListItem.CategoryHeader -> "cat_${item.category.code}"
                                is GlossaryListItem.EntryItem -> "entry_${item.entry.id}"
                            }
                        }
                    ) { _, item ->
                        when (item) {
                            is GlossaryListItem.CategoryHeader -> {
                                Text(
                                    text = "${item.category.code}. ${item.category.title.uppercase()}",
                                    color = palette.electricCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans,
                                    letterSpacing = 0.9.sp,
                                    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp, start = 2.dp)
                                )
                            }

                            is GlossaryListItem.EntryItem -> {
                                val entry = item.entry
                                val isExpanded = expandedIds.contains(entry.id)
                                GlossaryEntryCard(
                                    entry = entry,
                                    isExpanded = isExpanded,
                                    onToggleExpand = {
                                        expandedIds = if (isExpanded) {
                                            expandedIds - entry.id
                                        } else {
                                            expandedIds + entry.id
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private sealed class GlossaryListItem {
    data class CategoryHeader(val category: GlossaryCategory) : GlossaryListItem()
    data class EntryItem(val entry: AudioGlossaryEntry) : GlossaryListItem()
}

@Composable
private fun GlossaryCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = CinencciColors
    val typeMetrics = rememberEngineTypeMetrics()
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(
                if (selected) palette.electricCyan.copy(alpha = if (palette.isDark) 0.22f else 0.16f)
                else palette.secondarySurface
            )
            .border(
                width = 0.75.dp,
                color = if (selected) palette.electricCyan else palette.glassBorder,
                shape = RoundedCornerShape(100.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = typeMetrics.chipHorizontalPadding, vertical = typeMetrics.chipVerticalPadding)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.electricCyan else palette.textSecondary,
            fontSize = typeMetrics.metaSize,
            lineHeight = typeMetrics.metaLineHeight,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun GlossaryEntryCard(
    entry: AudioGlossaryEntry,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val palette = CinencciColors
    val typeMetrics = rememberEngineTypeMetrics()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(14.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f,
                borderColor = if (isExpanded) palette.electricCyan.copy(alpha = 0.45f) else palette.glassBorder,
                borderWidth = 0.75.dp
            )
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = typeMetrics.cardPaddingHorizontal, vertical = typeMetrics.cardPaddingVertical)
            .testTag("glossary_entry_${entry.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.term,
                    color = palette.textPrimary,
                    fontSize = typeMetrics.rowTitleSize,
                    lineHeight = typeMetrics.rowTitleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = entry.conciseDefinition,
                    color = palette.textSecondary,
                    fontSize = typeMetrics.bodySize,
                    lineHeight = typeMetrics.bodyLineHeight,
                    fontFamily = PlusJakartaSans
                )
            }
            Text(
                text = if (isExpanded) "−" else "+",
                color = if (isExpanded) palette.electricCyan else palette.textTertiary,
                fontSize = typeMetrics.cardTitleSize,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = palette.glassBorder)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "TECHNICAL EXPLANATION",
                        color = palette.electricCyan,
                        fontSize = typeMetrics.badgeSize,
                        lineHeight = typeMetrics.badgeLineHeight,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = entry.technicalExplanation,
                        color = palette.textSecondary,
                        fontSize = typeMetrics.bodySize,
                        lineHeight = typeMetrics.bodyLineHeight,
                        fontFamily = PlusJakartaSans
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "RELATION TO CINENCCI",
                        color = palette.bitPerfectEmerald,
                        fontSize = typeMetrics.badgeSize,
                        lineHeight = typeMetrics.badgeLineHeight,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = entry.relationToCinencci,
                        color = palette.textSecondary,
                        fontSize = typeMetrics.bodySize,
                        lineHeight = typeMetrics.bodyLineHeight,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }
    }
}
