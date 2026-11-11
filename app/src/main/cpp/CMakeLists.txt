cmake_minimum_required(VERSION 3.22)
project(nkarlens_translator CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(NOT CT2_INCLUDE_DIR)
    message(FATAL_ERROR "CT2_INCLUDE_DIR is required")
endif()
if(NOT CT2_LIBRARY)
    message(FATAL_ERROR "CT2_LIBRARY is required")
endif()
if(NOT SPM_INCLUDE_DIR)
    message(FATAL_ERROR "SPM_INCLUDE_DIR is required")
endif()
if(NOT SPM_LIBRARY)
    message(FATAL_ERROR "SPM_LIBRARY is required")
endif()

add_library(nkarlens_translator SHARED nkarlens_translator.cpp)

target_include_directories(nkarlens_translator PRIVATE
    ${CT2_INCLUDE_DIR}
    ${SPM_INCLUDE_DIR}
)

if(ABSL_INCLUDE_DIR)
    target_include_directories(nkarlens_translator PRIVATE ${ABSL_INCLUDE_DIR})
endif()

target_link_libraries(nkarlens_translator PRIVATE
    ${CT2_LIBRARY}
    ${SPM_LIBRARY}
    log
)

target_link_options(nkarlens_translator PRIVATE "-Wl,-z,max-page-size=16384")
