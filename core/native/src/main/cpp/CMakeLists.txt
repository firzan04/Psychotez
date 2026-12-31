cmake_minimum_required(VERSION 3.22)
project(assessforge_native LANGUAGES C CXX ASM)

# Three libraries come out of this file:
#   assessforge_core  CPU layout and thread pinning. No third-party code. Always built.
#   assessforge_pdf   Bridge to the ready-made PDFium. Always built.
#   assessforge_ai    llama.cpp and sherpa-onnx bridges. Skipped when ASSESSFORGE_STUB_NATIVE is ON.
# The same file also builds on a desktop, so the bridges can be tested without a phone.

option(ASSESSFORGE_STUB_NATIVE "Build without llama.cpp and sherpa-onnx" OFF)
set(ASSESSFORGE_PDFIUM_DIR "" CACHE PATH "folder with jniLibs/<abi>/libpdfium.so, or libpdfium.so on a desktop")
set(ASSESSFORGE_LLAMA_DIR "" CACHE PATH "llama.cpp source tree")
set(ASSESSFORGE_SHERPA_DIR "" CACHE PATH "sherpa-onnx folder with include/ and jniLibs/<abi>/, or lib/ on a desktop")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

if(ANDROID)
    find_library(LOG_LIB log)
else()
    find_package(JNI REQUIRED)
    find_package(Threads REQUIRED)
endif()

function(assessforge_common target)
    target_compile_options(${target} PRIVATE -O3 -fexceptions -frtti -Wall -Wextra -Werror=return-type -fvisibility=hidden)
    if(ANDROID)
        target_link_libraries(${target} PRIVATE ${LOG_LIB})
        # Android 15 and later may use 16 KB memory pages.
        target_link_options(${target} PRIVATE -Wl,-z,max-page-size=16384 -Wl,--no-undefined)
    else()
        target_include_directories(${target} PRIVATE ${JNI_INCLUDE_DIRS})
        target_link_libraries(${target} PRIVATE Threads::Threads)
    endif()
endfunction()

add_library(assessforge_core SHARED cpu_affinity_manager.cpp cpu_affinity_jni.cpp)
assessforge_common(assessforge_core)

set(PDFIUM_LIB "${ASSESSFORGE_PDFIUM_DIR}/libpdfium.so")
if(ANDROID)
    set(PDFIUM_LIB "${ASSESSFORGE_PDFIUM_DIR}/jniLibs/${ANDROID_ABI}/libpdfium.so")
endif()
if(EXISTS "${PDFIUM_LIB}")
    add_library(pdfium SHARED IMPORTED)
    set_target_properties(pdfium PROPERTIES IMPORTED_LOCATION "${PDFIUM_LIB}" IMPORTED_NO_SONAME ON)
    add_library(assessforge_pdf SHARED pdf_reader_jni.cpp)
    assessforge_common(assessforge_pdf)
    target_link_libraries(assessforge_pdf PRIVATE pdfium)
else()
    message(FATAL_ERROR "PDFium not found at '${PDFIUM_LIB}'. Run ./gradlew :core:native:fetchNativeDeps.")
endif()

if(ASSESSFORGE_STUB_NATIVE)
    message(STATUS "AssessForge: building without llama.cpp and sherpa-onnx")
    return()
endif()

if(NOT EXISTS "${ASSESSFORGE_LLAMA_DIR}/include/llama.h")
    message(FATAL_ERROR "llama.cpp not found at '${ASSESSFORGE_LLAMA_DIR}'. Run ./gradlew :core:native:fetchNativeDeps, or build with -PUSE_STUB_NATIVE=true.")
endif()
if(NOT EXISTS "${ASSESSFORGE_SHERPA_DIR}/include/sherpa-onnx/c-api/c-api.h")
    message(FATAL_ERROR "sherpa-onnx not found at '${ASSESSFORGE_SHERPA_DIR}'. Run ./gradlew :core:native:fetchNativeDeps, or build with -PUSE_STUB_NATIVE=true.")
endif()

# ---------- llama.cpp ----------
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    # One CPU library per arm64 generation. llama.cpp loads the best one the phone supports: on the
    # Helio G96 that is ARMv8.2 with dotprod and fp16. A global -march=armv8.2-a would crash older phones.
    set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
else()
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    if(ANDROID)
        # The Android x86_64 baseline stops at SSE4.2, and emulators often hide AVX.
        foreach(feature AVX AVX2 FMA F16C BMI2 AVX_VNNI AVX512)
            set(GGML_${feature} OFF CACHE BOOL "" FORCE)
        endforeach()
        set(GGML_SSE42 ON CACHE BOOL "" FORCE)
    endif()
endif()
add_subdirectory("${ASSESSFORGE_LLAMA_DIR}" "${CMAKE_BINARY_DIR}/llama.cpp")

# ---------- sherpa-onnx (prebuilt) ----------
set(SHERPA_LIB_DIR "${ASSESSFORGE_SHERPA_DIR}/lib")
if(ANDROID)
    set(SHERPA_LIB_DIR "${ASSESSFORGE_SHERPA_DIR}/jniLibs/${ANDROID_ABI}")
endif()
add_library(sherpa_onnx_c_api SHARED IMPORTED)
set_target_properties(sherpa_onnx_c_api PROPERTIES
    IMPORTED_LOCATION "${SHERPA_LIB_DIR}/libsherpa-onnx-c-api.so"
    IMPORTED_NO_SONAME ON
    INTERFACE_INCLUDE_DIRECTORIES "${ASSESSFORGE_SHERPA_DIR}/include")
if(NOT ANDROID)
    set_target_properties(sherpa_onnx_c_api PROPERTIES
        IMPORTED_NO_SONAME OFF
        IMPORTED_LINK_DEPENDENT_LIBRARIES "${SHERPA_LIB_DIR}/libonnxruntime.so")
endif()

add_library(assessforge_ai SHARED
    ai_library.cpp
    cpu_affinity_manager.cpp
    llama_evaluator_jni.cpp
    sherpa_bridge_jni.cpp)
assessforge_common(assessforge_ai)
target_link_libraries(assessforge_ai PRIVATE llama ggml sherpa_onnx_c_api)
if(GGML_BACKEND_DL)
    target_compile_definitions(assessforge_ai PRIVATE ASSESSFORGE_DYNAMIC_CPU_BACKENDS)
endif()
