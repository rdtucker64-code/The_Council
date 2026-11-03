cmake_minimum_required(VERSION 3.22.1)
project("stablediffusion_jni" C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

# Optimization flags for Snapdragon 8 Elite (Oryon CPU / Adreno 830 GPU)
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

find_library(vulkan-lib vulkan)
find_package(SPIRV-Headers CONFIG QUIET)

# Enable Vulkan GPU acceleration when Vulkan SDK/SPIRV-Headers are found, otherwise fallback to OpenMP CPU & Hexagon NPU
if (vulkan-lib AND SPIRV-Headers_FOUND)
    message(STATUS "Vulkan library and SPIRV-Headers found - enabling SD_VULKAN and GGML_VULKAN GPU acceleration")
    set(SD_VULKAN ON CACHE BOOL "" FORCE)
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    add_compile_definitions(SD_USE_VULKAN=1 GGML_USE_VULKAN=1)
else()
    message(STATUS "SPIRV-Headers or Vulkan host tools unavailable - defaulting to OpenMP CPU execution and Hexagon NPU backend")
    set(SD_VULKAN OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
endif()

if (EXISTS "$ENV{QNN_SDK_ROOT}" OR EXISTS "${QNN_SDK_ROOT}")
    message(STATUS "Qualcomm QNN SDK found at $ENV{QNN_SDK_ROOT} - enabling QNN NPU backend compilation")
    add_compile_definitions(CAMPFIRE_HAS_QNN=1)
else()
    message(STATUS "Qualcomm QNN SDK root ($ENV{QNN_SDK_ROOT}) not set. QNN NPU native core compilation skipped. See docs/QNN_SETUP.md.")
endif()

if (EXISTS "$ENV{HEXAGON_SDK_ROOT}" OR EXISTS "${HEXAGON_SDK_ROOT}")
    message(STATUS "Hexagon SDK root found - enabling GGML_HEXAGON NPU backend")
    set(GGML_HEXAGON ON CACHE BOOL "" FORCE)
    add_compile_definitions(GGML_USE_HEXAGON=1)
else()
    message(STATUS "Hexagon SDK root not set - disabling GGML_HEXAGON NPU backend")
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
        m
        atomic
)

if (vulkan-lib AND SD_VULKAN)
    target_link_libraries(stablediffusion_jni ${vulkan-lib})
endif()
