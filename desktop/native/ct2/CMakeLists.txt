cmake_minimum_required(VERSION 3.20)

if(POLICY CMP0091)
  cmake_policy(SET CMP0091 NEW)
endif()

project(cohere_ct2_worker LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CT2_INSTALL_DIR "" CACHE PATH "Path to installed CTranslate2 prefix")
set(SPM_INSTALL_DIR "" CACHE PATH "Path to installed SentencePiece prefix")

if(APPLE)
  set(CMAKE_OSX_DEPLOYMENT_TARGET "11.0" CACHE STRING "Minimum macOS version")
  set(CMAKE_BUILD_RPATH "@executable_path")
  set(CMAKE_INSTALL_RPATH "@executable_path")
endif()

if(MSVC)
  # Match CTranslate2 BUILD_SHARED_LIBS=ON (/MD)
  set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>DLL")
endif()

set(CT2_INCLUDE_HINTS "")
set(CT2_LIB_HINTS "")
if(CT2_INSTALL_DIR)
  list(APPEND CT2_INCLUDE_HINTS "${CT2_INSTALL_DIR}/include")
  list(APPEND CT2_LIB_HINTS "${CT2_INSTALL_DIR}/lib" "${CT2_INSTALL_DIR}/lib64")
endif()

set(SPM_INCLUDE_HINTS "")
set(SPM_LIB_HINTS "")
if(SPM_INSTALL_DIR)
  list(APPEND SPM_INCLUDE_HINTS "${SPM_INSTALL_DIR}/include")
  list(APPEND SPM_LIB_HINTS "${SPM_INSTALL_DIR}/lib" "${SPM_INSTALL_DIR}/lib64")
endif()

find_path(CT2_INCLUDE_DIR NAMES ctranslate2/translator.h HINTS ${CT2_INCLUDE_HINTS} REQUIRED)
find_library(CT2_LIBRARY NAMES ctranslate2 HINTS ${CT2_LIB_HINTS} REQUIRED)

find_path(SPM_INCLUDE_DIR NAMES sentencepiece_processor.h HINTS ${SPM_INCLUDE_HINTS} REQUIRED)
find_library(SPM_LIBRARY NAMES sentencepiece-static libsentencepiece-static sentencepiece HINTS ${SPM_LIB_HINTS} REQUIRED)

message(STATUS "Found CTranslate2 include: ${CT2_INCLUDE_DIR}")
message(STATUS "Found CTranslate2 library: ${CT2_LIBRARY}")
message(STATUS "Found SentencePiece include: ${SPM_INCLUDE_DIR}")
message(STATUS "Found SentencePiece library: ${SPM_LIBRARY}")

add_executable(cohere-ct2-worker cohere_ct2_worker.cpp)

target_include_directories(cohere-ct2-worker PRIVATE
  "${CT2_INCLUDE_DIR}"
  "${SPM_INCLUDE_DIR}"
)

target_link_libraries(cohere-ct2-worker PRIVATE
  "${CT2_LIBRARY}"
  "${SPM_LIBRARY}"
)

if(WIN32)
  target_compile_definitions(cohere-ct2-worker PRIVATE NOMINMAX WIN32_LEAN_AND_MEAN _CRT_SECURE_NO_WARNINGS)
endif()

if(APPLE)
  set_target_properties(cohere-ct2-worker PROPERTIES
    BUILD_RPATH "@executable_path"
    INSTALL_RPATH "@executable_path"
    BUILD_WITH_INSTALL_RPATH TRUE
  )
elseif(UNIX)
  set_target_properties(cohere-ct2-worker PROPERTIES
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
    BUILD_WITH_INSTALL_RPATH TRUE
  )
endif()

install(TARGETS cohere-ct2-worker RUNTIME DESTINATION bin)
