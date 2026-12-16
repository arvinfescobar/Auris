cmake_minimum_required(VERSION 3.22.1)
project(cinencci_aaudio LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_C_EXTENSIONS ON)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(SAF_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/saf)
set(SAF_BLAS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/saf_blas)
set(EIGEN_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/eigen)

# Clean ISC / BSD-3-Clause / Zlib SAF modules ONLY (NO GPLv2 saf_tracker / saf_hades)
set(SAF_SOURCES
    ${SAF_DIR}/framework/modules/saf_cdf4sap/saf_cdf4sap.c
    ${SAF_DIR}/framework/modules/saf_hoa/saf_hoa.c
    ${SAF_DIR}/framework/modules/saf_hoa/saf_hoa_internal.c
    ${SAF_DIR}/framework/modules/saf_hrir/saf_default_hrirs.c
    ${SAF_DIR}/framework/modules/saf_hrir/saf_hrir.c
    ${SAF_DIR}/framework/modules/saf_reverb/saf_reverb.c
    ${SAF_DIR}/framework/modules/saf_reverb/saf_reverb_internal.c
    ${SAF_DIR}/framework/modules/saf_sh/saf_sh.c
    ${SAF_DIR}/framework/modules/saf_sh/saf_sh_internal.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/saf_sofa_reader.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/mysofa.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/internal/hdf_dataobject.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/internal/hdf_fractalhead.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/internal/hdf_reader.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/internal/kdtree.c
    ${SAF_DIR}/framework/modules/saf_sofa_reader/libmysofa/internal/mysofa_internal.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_bessel.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_complex.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_decor.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_dvf.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_fft.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_filters.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_geometry.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_latticeCoeffs.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_loudspeaker_presets.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_matrixConv.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_misc.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_pitch.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_qmf.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_sensorarray_presets.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_sort.c
    ${SAF_DIR}/framework/modules/saf_utilities/saf_utility_veclib.c
    ${SAF_DIR}/framework/modules/saf_vbap/saf_vbap.c
    ${SAF_DIR}/framework/modules/saf_vbap/saf_vbap_internal.c
    ${SAF_DIR}/framework/resources/afSTFT/afSTFT_internal.c
    ${SAF_DIR}/framework/resources/afSTFT/afSTFTlib.c
    ${SAF_DIR}/framework/resources/convhull_3d/convhull_3d.c
    ${SAF_DIR}/framework/resources/kissFFT/kiss_fft.c
    ${SAF_DIR}/framework/resources/kissFFT/kiss_fftr.c
    ${SAF_DIR}/framework/resources/md_malloc/md_malloc.c
    ${SAF_DIR}/framework/resources/speex_resampler/resample.c
    ${SAF_DIR}/framework/resources/zlib/adler32.c
    ${SAF_DIR}/framework/resources/zlib/compress.c
    ${SAF_DIR}/framework/resources/zlib/crc32.c
    ${SAF_DIR}/framework/resources/zlib/deflate.c
    ${SAF_DIR}/framework/resources/zlib/infback.c
    ${SAF_DIR}/framework/resources/zlib/inffast.c
    ${SAF_DIR}/framework/resources/zlib/inflate.c
    ${SAF_DIR}/framework/resources/zlib/inftrees.c
    ${SAF_DIR}/framework/resources/zlib/trees.c
    ${SAF_DIR}/framework/resources/zlib/uncompr.c
    ${SAF_DIR}/framework/resources/zlib/zutil.c
    ${SAF_BLAS_DIR}/cinencci_blas_lapacke.cpp
)

add_library(cinencci_saf_core STATIC ${SAF_SOURCES})

target_include_directories(cinencci_saf_core PUBLIC
    ${SAF_DIR}/framework/include
    ${SAF_BLAS_DIR}/include
    ${EIGEN_DIR}
)

target_compile_definitions(cinencci_saf_core PUBLIC
    SAF_USE_OPEN_BLAS_AND_LAPACKE
    SAF_ENABLE_SOFA_READER_MODULE
    _GNU_SOURCE
)

target_compile_options(cinencci_saf_core PRIVATE
    -O3
    -w
)

set(LIBUSB_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/libusb)

add_library(usb1.0 SHARED
    ${LIBUSB_DIR}/libusb/core.c
    ${LIBUSB_DIR}/libusb/descriptor.c
    ${LIBUSB_DIR}/libusb/hotplug.c
    ${LIBUSB_DIR}/libusb/io.c
    ${LIBUSB_DIR}/libusb/sync.c
    ${LIBUSB_DIR}/libusb/strerror.c
    ${LIBUSB_DIR}/libusb/os/linux_usbfs.c
    ${LIBUSB_DIR}/libusb/os/events_posix.c
    ${LIBUSB_DIR}/libusb/os/threads_posix.c
    ${LIBUSB_DIR}/libusb/os/linux_netlink.c
)

target_include_directories(usb1.0
    PRIVATE
    ${LIBUSB_DIR}/android
    ${LIBUSB_DIR}/libusb/os
    PUBLIC
    ${LIBUSB_DIR}/libusb
)

target_compile_definitions(usb1.0 PRIVATE
    HAVE_CONFIG_H=1
)

target_compile_options(usb1.0 PRIVATE
    -O3
    -fvisibility=hidden
    -pthread
    -w
)

find_library(log-lib log)
find_library(aaudio-lib aaudio)
find_library(mediandk-lib mediandk)
find_library(m-lib m)

target_link_libraries(usb1.0
    ${log-lib}
)

add_library(cinencci_aaudio SHARED
    aaudio_jni.cpp
    ande_jni.cpp
    CinencciAAudioEngine.cpp
    CinencciAiffPcmReader.cpp
    CinencciAlacDecoder.cpp
    CinencciDsdDecoder.cpp
    CinencciFirConvolver.cpp
    CinencciFlacDecoder.cpp
    CinencciNativeDecoder.cpp
    CinencciPcmSimd.cpp
    CinencciSofaReader.cpp
    CinencciSpatialEngine.cpp
    CinencciUsbDacEngine.cpp
    CinencciWavPcmReader.cpp
    SpectralAnalyzer.cpp
)

target_include_directories(cinencci_aaudio PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${SAF_DIR}/framework/resources/kissFFT
    ${SAF_DIR}/framework/resources/speex_resampler
    ${SAF_DIR}/framework/resources/zlib
    ${LIBUSB_DIR}/libusb
)

target_compile_options(cinencci_aaudio PRIVATE
    -O3
    -Wall
    -Wextra
    -Wno-unused-parameter
)

target_link_libraries(cinencci_aaudio
    cinencci_saf_core
    usb1.0
    ${aaudio-lib}
    ${mediandk-lib}
    ${log-lib}
    ${m-lib}
    dl
)
