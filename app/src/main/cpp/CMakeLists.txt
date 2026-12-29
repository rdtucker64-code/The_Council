cmake_minimum_required(VERSION 3.22.1)
project("stablediffusion_jni" C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

# Optimization flags for Snapdragon 8 Elite (Oryon CPU / Adreno 830 GPU / Hexagon V79 NPU)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -ffast-math -fno-finite-math-only")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffast-math -fno-finite-math-only")

if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+fp16+dotprod")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+fp16+dotprod")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)
endif()

include(FetchContent)

set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_TESTS OFF CACHE BOOL "" FORCE)

# Configure dynamic OpenCL loader (opencl_dlopen) for Adreno GPU acceleration via ggml-opencl
set(CAMPFIRE_OPENCL_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../.artifacts/local-dream-src/app/src/main/cpp/3rdparty/MNN/3rd_party/OpenCLHeaders" CACHE PATH "" FORCE)

if (EXISTS "${CAMPFIRE_OPENCL_INCLUDE_DIR}/CL/cl.h")
    message(STATUS "OpenCL headers found at ${CAMPFIRE_OPENCL_INCLUDE_DIR} - enabling Adreno OpenCL GPU acceleration (SD_OPENCL + GGML_OPENCL)")
    add_library(opencl_dlopen STATIC opencl_dlopen.cpp)
    target_include_directories(opencl_dlopen PUBLIC "${CAMPFIRE_OPENCL_INCLUDE_DIR}")
    set_target_properties(opencl_dlopen PROPERTIES POSITION_INDEPENDENT_CODE ON)
    target_link_libraries(opencl_dlopen PUBLIC dl log)

    list(APPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/cmake")
    set(SD_OPENCL ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_EMBED_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_USE_ADRENO_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_TARGET_VERSION "220" CACHE STRING "" FORCE)
    add_compile_definitions(SD_USE_OPENCL=1 GGML_USE_OPENCL=1)
else()
    message(STATUS "OpenCL headers not found at ${CAMPFIRE_OPENCL_INCLUDE_DIR} - disabling OpenCL GPU backend")
    set(SD_OPENCL OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
endif()

find_library(vulkan-lib vulkan)
find_package(SPIRV-Headers CONFIG QUIET)

# Enable Vulkan GPU acceleration when Vulkan SDK/SPIRV-Headers are found
if (vulkan-lib AND SPIRV-Headers_FOUND)
    message(STATUS "Vulkan library and SPIRV-Headers found - enabling SD_VULKAN and GGML_VULKAN GPU acceleration")
    set(SD_VULKAN ON CACHE BOOL "" FORCE)
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    add_compile_definitions(SD_USE_VULKAN=1 GGML_USE_VULKAN=1)
else()
    set(SD_VULKAN OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
endif()

# Locate Qualcomm QNN SDK Root (environment variable or local installation)
if (NOT QNN_SDK_ROOT AND DEFINED ENV{QNN_SDK_ROOT} AND EXISTS "$ENV{QNN_SDK_ROOT}")
    set(QNN_SDK_ROOT "$ENV{QNN_SDK_ROOT}")
elseif (NOT QNN_SDK_ROOT AND EXISTS "D:/Downloads/v2.51.0.260929/qairt/2.51.0.260929")
    set(QNN_SDK_ROOT "D:/Downloads/v2.51.0.260929/qairt/2.51.0.260929")
endif()

set(CAMPFIRE_JNILIBS_ARM64_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a")

if (QNN_SDK_ROOT AND EXISTS "${QNN_SDK_ROOT}/include/QNN")
    message(STATUS "Qualcomm QNN SDK found at ${QNN_SDK_ROOT} - enabling QNN HTP/GPU/CPU integration")
    add_compile_definitions(CAMPFIRE_HAS_QNN=1)

    # Ensure companion Hexagon V79 DSP runtime and NetRun extensions are staged in jniLibs/arm64-v8a
    if (EXISTS "${QNN_SDK_ROOT}/lib/hexagon-v79/unsigned/libQnnHtpV79.so" AND NOT EXISTS "${CAMPFIRE_JNILIBS_ARM64_DIR}/libQnnHtpV79.so")
        file(COPY "${QNN_SDK_ROOT}/lib/hexagon-v79/unsigned/libQnnHtpV79.so" DESTINATION "${CAMPFIRE_JNILIBS_ARM64_DIR}")
        message(STATUS "Staged companion DSP library libQnnHtpV79.so into ${CAMPFIRE_JNILIBS_ARM64_DIR}")
    endif()
    if (EXISTS "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnHtpNetRunExtensions.so" AND NOT EXISTS "${CAMPFIRE_JNILIBS_ARM64_DIR}/libQnnHtpNetRunExtensions.so")
        file(COPY "${QNN_SDK_ROOT}/lib/aarch64-android/libQnnHtpNetRunExtensions.so" DESTINATION "${CAMPFIRE_JNILIBS_ARM64_DIR}")
        message(STATUS "Staged libQnnHtpNetRunExtensions.so into ${CAMPFIRE_JNILIBS_ARM64_DIR}")
    endif()
elseif (EXISTS "${CAMPFIRE_JNILIBS_ARM64_DIR}/libQnnHtp.so")
    message(STATUS "Packaged QNN libraries detected in ${CAMPFIRE_JNILIBS_ARM64_DIR} - enabling QNN runtime loader")
    add_compile_definitions(CAMPFIRE_HAS_QNN_LIBS=1)
else()
    message(STATUS "Qualcomm QNN SDK root not set. QNN NPU native core compilation skipped.")
endif()

if (EXISTS "$ENV{HEXAGON_SDK_ROOT}" OR EXISTS "${HEXAGON_SDK_ROOT}")
    message(STATUS "Hexagon SDK root found - enabling GGML_HEXAGON NPU backend")
    set(GGML_HEXAGON ON CACHE BOOL "" FORCE)
    add_compile_definitions(GGML_USE_HEXAGON=1)
else()
    set(GGML_HEXAGON OFF CACHE BOOL "" FORCE)
endif()

set(GGML_OPENMP ON CACHE BOOL "" FORCE)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -fopenmp")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -fopenmp")

if (EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion/CMakeLists.txt")
    message(STATUS "Using local stable-diffusion source at ${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion")
    FetchContent_Declare(
        stable-diffusion
        SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion"
    )
else()
    FetchContent_Declare(
        stable-diffusion
        GIT_REPOSITORY https://github.com/leejet/stable-diffusion.cpp.git
        GIT_TAG master
        GIT_SHALLOW TRUE
        GIT_CONFIG core.longpaths=true
    )
endif()
FetchContent_MakeAvailable(stable-diffusion)

include_directories(${CMAKE_CURRENT_SOURCE_DIR})
include_directories(${stable-diffusion_SOURCE_DIR})

add_library(
        stablediffusion_jni
        SHARED
        stablediffusion_jni.cpp
)

if (QNN_SDK_ROOT AND EXISTS "${QNN_SDK_ROOT}/include/QNN")
    target_include_directories(stablediffusion_jni PRIVATE "${QNN_SDK_ROOT}/include/QNN")
    target_compile_definitions(stablediffusion_jni PRIVATE CAMPFIRE_HAS_QNN=1)
endif()

if (SD_OPENCL)
    target_compile_definitions(stablediffusion_jni PRIVATE SD_USE_OPENCL=1 GGML_USE_OPENCL=1)
endif()

if (SD_VULKAN)
    target_compile_definitions(stablediffusion_jni PRIVATE SD_USE_VULKAN=1)
endif()

find_library(log-lib log)
find_library(android-lib android)
find_library(jnigraphics-lib jnigraphics)

target_link_libraries(
        stablediffusion_jni
        stable-diffusion
        ${log-lib}
        ${android-lib}
        ${jnigraphics-lib}
        dl
        m
        atomic
)

if (SD_OPENCL)
    target_link_libraries(stablediffusion_jni opencl_dlopen)
endif()

if (vulkan-lib AND SD_VULKAN)
    target_link_libraries(stablediffusion_jni ${vulkan-lib})
endif()

# ---------------------------------------------------------------------------
# Isolated CPU-only whisper.cpp v1.8.3 JNI library (arm64-v8a only).
# Compiled directly with hidden visibility + version script so ZERO ggml_*
# or whisper_* symbols can collide with libstablediffusion_jni.so.
# ---------------------------------------------------------------------------
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(WHISPER_VENDOR_DIR "${CMAKE_CURRENT_SOURCE_DIR}/whisper")
    set(WHISPER_GGML_DIR "${WHISPER_VENDOR_DIR}/ggml")

    set(WHISPER_JNI_SOURCES
        "${CMAKE_CURRENT_SOURCE_DIR}/whisper_jni.cpp"
        "${WHISPER_VENDOR_DIR}/src/whisper.cpp"
        "${WHISPER_GGML_DIR}/src/ggml.c"
        "${WHISPER_GGML_DIR}/src/ggml.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-alloc.c"
        "${WHISPER_GGML_DIR}/src/ggml-backend.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-backend-reg.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-opt.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-quants.c"
        "${WHISPER_GGML_DIR}/src/ggml-threading.cpp"
        "${WHISPER_GGML_DIR}/src/gguf.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/ggml-cpu.c"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/ggml-cpu.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/repack.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/hbm.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/quants.c"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/traits.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/amx/amx.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/amx/mmq.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/binary-ops.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/unary-ops.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/vec.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/ops.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/arch/arm/quants.c"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/arch/arm/repack.cpp"
        "${WHISPER_GGML_DIR}/src/ggml-cpu/llamafile/sgemm.cpp"
    )

    add_library(whisper_jni SHARED ${WHISPER_JNI_SOURCES})

    target_include_directories(whisper_jni BEFORE PRIVATE
        "${WHISPER_VENDOR_DIR}/include"
        "${WHISPER_VENDOR_DIR}/src"
        "${WHISPER_GGML_DIR}/include"
        "${WHISPER_GGML_DIR}/src"
        "${WHISPER_GGML_DIR}/src/ggml-cpu"
    )

    target_compile_definitions(whisper_jni PRIVATE
        WHISPER_VERSION="1.8.3"
        GGML_VERSION="0.9.5"
        GGML_COMMIT="2eeeba56"
        GGML_USE_CPU
        GGML_USE_LLAMAFILE
        GGML_SCHED_MAX_COPIES=4
        _XOPEN_SOURCE=600
        _GNU_SOURCE
    )

    target_compile_options(whisper_jni PRIVATE
        -O3
        -fno-fast-math
        -fno-openmp
        -march=armv8.2-a+fp16+dotprod
        -fvisibility=hidden
        $<$<COMPILE_LANGUAGE:CXX>:-fvisibility-inlines-hidden>
        -ffunction-sections
        -fdata-sections
        -Wno-unused-function
    )

    target_link_options(whisper_jni PRIVATE
        -fno-openmp
        -Wl,--gc-sections
        -Wl,--exclude-libs,ALL
        -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/whisper_jni.map
    )

    target_link_libraries(whisper_jni PRIVATE
        ${log-lib}
        ${android-lib}
        dl
        m
        atomic
    )
endif()
