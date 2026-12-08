# Auris

Auris is an offline-first Android music player built with Kotlin, Jetpack Compose (Material 3), and native C++17 NDK audio/DSP modules.

## Key Capabilities

- **Audio Transport & Output Inspection**: Native AAudio (MMAP Exclusive & Shared), AudioTrack Direct/Offload, Android 14+ `AudioMixerAttributes` USB Bit-Perfect negotiation, and negotiated Bluetooth A2DP codec telemetry.
- **64-bit Studio DSP & Spatial Audio**: Double-precision Parametric EQ, Crossfeed, Pultec-style EQ, Tube Harmonics, Stereo Width, partitioned FFT FIR convolution (custom `.wav` IR import), 4-stem Acoustic Isolation, and native C++ Spatial Audio Framework (SAF) Binaural/Ambisonics/SOFA HRTF rendering with 3-DOF head tracking.
- **Audio Signal Diagnostics**: Honest audio signal-path reporting, true-peak anti-clipping protection, real-time 64-band FFT spectrum visualization, and accurate Dynamic Range (DR) detection from embedded tags or offline PCM signal analysis.
- **Library & Playback Experience**: Storage Access Framework / MediaStore hybrid scanning, synced `.lrc` & embedded lyrics, cue/bookmark loop regions, home screen playback widgets, and adaptive layouts for phones, foldables, tablets, and DAPs.

## Tech Stack

- **UI**: Kotlin, Jetpack Compose, Material Design 3, Coil
- **Database**: Room (`AppDatabase`) with versioned migrations
- **Native / NDK**: C++17, CMake (`3.22.1`), NDK (`28.2.13676358`), AAudio, MediaNDK, SAF, KissFFT, Eigen, libmysofa, zlib
- **Testing**: JUnit4, Kotlin Coroutines Test, Robolectric

## Setup & Installation

1. **Prerequisites**
   - Android Studio / Android Gradle Plugin compatible with `compileSdk = 36`, `minSdk = 26`, `targetSdk = 36`
   - Android NDK `28.2.13676358` and CMake `3.22.1`
   - JDK 11+

2. **Environment Configuration**
   - Copy `.env.example` to `.env` if you need local Secrets Gradle Plugin properties (`.env` is ignored by Git).
   - For release builds, configure signing environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) instead of committing keystore credentials.

3. **Build & Run**
   ```bash
   ./gradlew :app:assembleDebug
   ```

4. **Run Tests**
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
