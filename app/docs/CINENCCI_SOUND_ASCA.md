# Cinencci Sound — ASCA (Adaptive Spectral Correction Algorithm)

## Overview

**Cinencci Sound** is powered by **ASCA (Adaptive Spectral Correction Algorithm)**, a real-time content-adaptive digital signal processing engine operating in IEEE-754 64-bit floating-point precision. Unlike static headphone target presets or conventional automatic equalizers, ASCA analyzes the incoming musical program continuously across bass, midrange, and treble critical bands and derives subtle, bounded, phase-coherent dynamic corrections that preserve dynamics, transients, and stereo imaging.

No external sliders or tuning pages are exposed: **Cinencci Sound** operates as a single-tap switch in Now Playing and is automatically bypassed when bit-perfect raw USB/hardware transport is claimed.

---

## Signal Flow & Threading Architecture

```text
Audio Callback Thread (Zero Allocations, Zero Locks, Zero FFTs)
  Stereo Double/Float Frames
      │
      ├──► Lock-Free SPSC Ring Buffer (65,536 samples) ──► Dedicated Worker Thread ("Cinencci-ASCA-Worker")
      │                                                         │
      │                                                         ├── Dual-Resolution STFT (Short ~5ms + Long ~43ms @ 48kHz)
      │                                                         ├── 24-Band Glasberg-Moore ERB Auditory Filterbank (<= 0.45*fs)
      │                                                         ├── Simultaneous Masking Estimator (Zwicker spreading)
      │                                                         ├── Temporal Masking & Transient Flux Protection
      │                                                         ├── Sibilance Detector (5.0–9.8 kHz vocal vs cymbal discrimination)
      │                                                         ├── Harshness Estimator (2.0–5.4 kHz persistent narrow resonance)
      │                                                         ├── Spectral Separation & Broad Balance Refinement
      │                                                         └── Hysteresis Controller + PEQ/FIR Coexistence Scaling
      │                                                               │
      │                                                               ▼
      │                                                    AtomicReference<AscaPublishedCorrection>
      │                                                               │
      ▼ (Atomic Snapshot Read + Staleness Underrun Guard) ◄───────────┘
  Stage 0: 64-bit TDF-II 1.2 Hz Infrasonic DC Stabilizer
      │
      ▼
  Stages 1–5: Smoothly Slewed 64-bit Dynamic TDF-II Parametric Biquads
      ├── Band 1: Bass Masking Management        (-2.0 dB ..  0.0 dB)
      ├── Band 2: Midrange Masking / Balance     (-1.5 dB .. +1.5 dB)
      ├── Band 3: Upper-Mid Harshness Suppressor (-3.0 dB ..  0.0 dB)
      ├── Band 4: Dynamic Sibilance Control      (-3.0 dB ..  0.0 dB)
      └── Band 5: Spectral Separation Refinement (-1.5 dB .. +1.5 dB)
      │
      ▼
  Raised-Cosine (~18 ms) Click-Free Crossfade & Denormal/NaN Guard
```

---

## Module Structure

- `app/src/main/java/com/example/audio/dsp/asca/AscaModels.kt`: ERB band descriptors, PEQ/FIR coexistence snapshot (`AscaExternalDspContext`), telemetry, and immutable atomic correction packets (`AscaPublishedCorrection`).
- `app/src/main/java/com/example/audio/dsp/asca/AscaAuditoryAnalyzer.kt`: Preallocated dual-resolution radix-2 STFT (`Blackman-Harris` long window + `Hann` short window) and 24-band ERB perceptual metrics (Wiener spectral flatness, tonality index, parabolic peak frequency, ISO-226 sensitivity weighting, positive HF spectral flux).
- `app/src/main/java/com/example/audio/dsp/asca/AscaMaskingAndPerceptualEstimator.kt`: Critical-band simultaneous masking spreading, temporal pre/post-masking transient protection, sibilance vs. broadband cymbal discrimination, harshness vs. smooth brightness separation, and broadband tilt estimation.
- `app/src/main/java/com/example/audio/dsp/asca/AscaCorrectionController.kt`: Asymmetric attack/release envelopes, dual-threshold hysteresis gating, PEQ/FIR coexistence scaling, aggregate positive headroom capping (`<= +1.5 dB`), and normalized 64-bit biquad coefficient synthesis strictly clamped below Nyquist (`<= 0.45 * fs`).
- `app/src/main/java/com/example/audio/dsp/CinencciSoundProfile.kt`: `CinencciSoundProcessor` real-time 64-bit audio stage, lock-free SPSC producer/consumer bridge, worker lifecycle, per-sample coefficient slewing, and `measureThdPlusN()` verification harness.

---

## Coexistence & Engine Integration

- **Parametric EQ, FIR Convolution & SAF Spatial**: When Master DSP stages are active alongside Cinencci Sound, `DspProcessor` supplies `DspSettings` context so ASCA scales back overlapping band corrections rather than double-attenuating or fighting intentional user curves.
- **Transport Support**: Operates identically before PCM sink packing across AAudio MMAP Exclusive, AAudio Shared, AudioTrack Direct, Native USB Audio, Bluetooth Pre-Transmission, and Generic USB (`libusb`).
- **Bit-Perfect Transparency**: Whenever Cinencci Sound is enabled or ramping, transport status explicitly reports non-bit-perfect processing (`CINENCCI SOUND` active) and never falsely claims `BIT_PERFECT`.

---

## Known Experimental Aspects & Design Boundaries

1. **Synthetic vs. Listening Calibration**: Masking thresholds, sibilance selectivity, and harshness persistence constants are derived from psychoacoustic models (ERB/Zwicker spreading, ISO-226 contour) and validated against synthetic signals; final perceptual tuning on real-world studio masters remains empirical.
2. **Acoustic & Transducer Independence**: ASCA analyzes the electrical audio signal only; it cannot measure headphone cup resonances or ear-canal coupling without user FIR/PEQ presets.
3. **Sample Rate Scaling Boundaries**: Supported cleanly from `8 kHz` to `768 kHz` respecting Nyquist (`< 0.45 * fs`) without forced resampling. Above `48 kHz`, primary critical-band modeling remains concentrated in the `20 Hz – 20 kHz` auditory span while tracking ultrasonic energy presence separately.
