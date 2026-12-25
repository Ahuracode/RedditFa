cmake_minimum_required(VERSION 3.22.1)
project(redditfa_llama VERSION 1.0.0 LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ==============================================================================
# llama.cpp configuration
# ==============================================================================
# Option 1: Build from source (set LLAMA_BUILD_FROM_SOURCE=ON)
# Option 2: Use pre-built library (default, set LLAMA_PREBUILT_DIR)
# ==============================================================================

option(LLAMA_BUILD_FROM_SOURCE "Build llama.cpp from source" OFF)

# Paths configuration
set(LLAMA_CPP_DIR ${CMAKE_SOURCE_DIR}/llama.cpp CACHE PATH "Path to llama.cpp source directory")
set(LLAMA_PREBUILT_DIR ${CMAKE_SOURCE_DIR}/prebuilt CACHE PATH "Path to pre-built llama library")

if(LLAMA_BUILD_FROM_SOURCE)
    # ==============================================================================
    # Option 1: Build llama.cpp from source
    # ==============================================================================
    if(EXISTS ${LLAMA_CPP_DIR}/CMakeLists.txt)
        message(STATUS "Building llama.cpp from source: ${LLAMA_CPP_DIR}")
        
        # Configure llama.cpp build options
        set(LLAMA_STATIC ON CACHE BOOL "Build llama as static library")
        set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "Don't build examples")
        set(LLAMA_BUILD_TESTS OFF CACHE BOOL "Don't build tests")
        set(LLAMA_BUILD_SERVER OFF CACHE BOOL "Don't build server")
        
        add_subdirectory(${LLAMA_CPP_DIR} llama_build)
        
        set(LLAMA_INCLUDE_DIRS ${LLAMA_CPP_DIR}/include ${LLAMA_CPP_DIR})
        set(LLAMA_LIBRARIES llama)
    else()
        message(FATAL_ERROR "llama.cpp source not found at ${LLAMA_CPP_DIR}. "
                "Please clone llama.cpp or set LLAMA_CPP_DIR correctly.")
    endif()
else()
    # ==============================================================================
    # Option 2: Use pre-built llama library
    # ==============================================================================
    set(LLAMA_PREBUILT_LIB_DIR ${LLAMA_PREBUILT_DIR}/${ANDROID_ABI})
    
    if(EXISTS ${LLAMA_PREBUILT_LIB_DIR}/libllama.a)
        message(STATUS "Using pre-built llama library: ${LLAMA_PREBUILT_LIB_DIR}")
        
        # Import pre-built static library
        add_library(llama STATIC IMPORTED)
        set_target_properties(llama PROPERTIES
            IMPORTED_LOCATION ${LLAMA_PREBUILT_LIB_DIR}/libllama.a
        )
        
        # Include directories for pre-built
        set(LLAMA_INCLUDE_DIRS 
            ${LLAMA_PREBUILT_DIR}/include
            ${LLAMA_PREBUILT_DIR}
        )
        set(LLAMA_LIBRARIES llama)
    elseif(EXISTS ${LLAMA_PREBUILT_LIB_DIR}/libllama.so)
        message(STATUS "Using pre-built llama shared library: ${LLAMA_PREBUILT_LIB_DIR}")
        
        # Import pre-built shared library
        add_library(llama SHARED IMPORTED)
        set_target_properties(llama PROPERTIES
            IMPORTED_LOCATION ${LLAMA_PREBUILT_LIB_DIR}/libllama.so
        )
        
        set(LLAMA_INCLUDE_DIRS 
            ${LLAMA_PREBUILT_DIR}/include
            ${LLAMA_PREBUILT_DIR}
        )
        set(LLAMA_LIBRARIES llama)
    else()
        message(WARNING "Pre-built llama library not found at ${LLAMA_PREBUILT_LIB_DIR}. "
                "Building without llama linkage. Set LLAMA_BUILD_FROM_SOURCE=ON to build from source, "
                "or provide pre-built libraries in ${LLAMA_PREBUILT_DIR}/${ANDROID_ABI}/")
        set(LLAMA_INCLUDE_DIRS "")
        set(LLAMA_LIBRARIES "")
    endif()
endif()

# ==============================================================================
# JNI Bridge Library
# ==============================================================================
add_library(
    redditfa_llama
    SHARED
    llama_jni.cpp
)

# Set include directories
target_include_directories(
    redditfa_llama
    PRIVATE
    ${CMAKE_SOURCE_DIR}
    ${LLAMA_INCLUDE_DIRS}
)

# Link libraries
target_link_libraries(
    redditfa_llama
    PRIVATE
    ${LLAMA_LIBRARIES}
    android
    log
)

# Compiler definitions
target_compile_definitions(
    redditfa_llama
    PRIVATE
    $<$<BOOL:${LLAMA_LIBRARIES}>:LLAMA_AVAILABLE>
)
