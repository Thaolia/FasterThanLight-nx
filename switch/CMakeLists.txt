cmake_minimum_required(VERSION 3.22)
project(WormholeNX VERSION 0.1.0 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

# src/ holds the transpiled classes, the Clearwing VM runtime (src/*.cpp) and our platform
# natives (src/native/**). include/ is the runtime's bundled third-party headers (asmjit...).
file(GLOB_RECURSE VM_SOURCES CONFIGURE_DEPENDS src/*.cpp src/*.c)
if(NINTENDO_SWITCH)
    # devkitPro's switch-glad is bound to libnx/EGL; the vendored glad loader is desktop-only.
    list(FILTER VM_SOURCES EXCLUDE REGEX "/native/glad/")
endif()

add_executable(${PROJECT_NAME} ${VM_SOURCES})
# Clearwing's null / cast / array-bounds checks and per-statement line numbers. OFF compiles them
# out (the transpile step patches Clearwing.h so these values are honoured); a Java null
# dereference then crashes instead of throwing. See docs/RUNTIME_GAPS.md.
option(WORMHOLE_RUNTIME_CHECKS "Clearwing value checks and line numbers in the transpiled code" ON)
if(NOT WORMHOLE_RUNTIME_CHECKS)
    target_compile_definitions(${PROJECT_NAME} PRIVATE USE_VALUE_CHECKS=0 USE_LINE_NUMBERS=0)
endif()
target_include_directories(${PROJECT_NAME} PRIVATE src include src/native)
target_compile_options(${PROJECT_NAME} PRIVATE
    $<$<COMPILE_LANGUAGE:CXX>:-Wno-volatile>
    -Wno-return-type
)
# Clearwing GC thresholds (bytes). The defaults assume a desktop with gigabytes of RAM; the Switch
# gives an application ~3.2 GB, so collect early and fail loudly well before the OS refuses memory.
# Collected objects are freed by the game thread in slices (see patchClearwingRuntime), so the
# heap stays above the live size for some seconds after a collection: keep the "collect on every
# allocation" threshold well above the ~300 MB peaks seen in play. A collection marks the 1.1 to
# 1.6 M live objects in ~120 ms on the Switch, so collect every ~4 M allocations or 256 MiB of
# growth (about a minute in flight, see docs/TESTPLAN.md) rather than Clearwing's 1 M / 64 MiB
# (every 10 to 15 s); the garbage waits in the heap, ~65 bytes per object.
target_compile_definitions(${PROJECT_NAME} PRIVATE
    GC_HEAP_THRESHOLD=805306368
    GC_HEAP_OOM_THRESHOLD=1610612736
    GC_MEM_THRESHOLD=268435456
    GC_OBJECT_THRESHOLD=4000000
)

if(NINTENDO_SWITCH)
    find_package(ZLIB REQUIRED)
    find_library(ZZIP_LIBRARY NAMES zzip REQUIRED)
    find_library(FFI_LIBRARY NAMES ffi REQUIRED)
    # Desktop OpenGL on the Switch: glad loader + EGL + mesa (glapi/nouveau); audio: openal-soft.
    # devkitPro's openal-soft is built with its SDL2 backend (openal.pc does not say so), hence
    # SDL2 right after it; static link order: dependents first, libnx last.
    target_link_libraries(${PROJECT_NAME} PRIVATE
        glad openal SDL2 EGL glapi drm_nouveau
        ${ZZIP_LIBRARY} ${FFI_LIBRARY} ZLIB::ZLIB nx
    )
    # Thread bookkeeping for the exit log (SwitchNative.cpp, logLiveThreads).
    target_link_options(${PROJECT_NAME} PRIVATE -Wl,--wrap=threadCreate -Wl,--wrap=__syscall_thread_create)

    if(DEFINED ENV{APP_TITLE})
        set(NACP_NAME "$ENV{APP_TITLE}")
    else()
        set(NACP_NAME "${PROJECT_NAME}")
    endif()
    if(DEFINED ENV{APP_AUTHOR})
        set(NACP_AUTHOR "$ENV{APP_AUTHOR}")
    else()
        set(NACP_AUTHOR "Pocket Wormhole contributors")
    endif()
    if(DEFINED ENV{APP_VERSION})
        set(NACP_VERSION "$ENV{APP_VERSION}")
    else()
        set(NACP_VERSION "${PROJECT_VERSION}")
    endif()
    # Ryujinx's JIT aborts on the GCS register read inside GCC 16's libgcc unwinder (guarded, never
    # executed on hardware); rewrite it before the NRO is made. See tools/patch_ryujinx_mrs.py.
    add_custom_command(TARGET ${PROJECT_NAME} POST_BUILD
        COMMAND python3 ${CMAKE_SOURCE_DIR}/tools/patch_ryujinx_mrs.py $<TARGET_FILE:${PROJECT_NAME}>
        VERBATIM)
    # A changed patch table must relink (POST_BUILD only runs with the link step).
    set_property(TARGET ${PROJECT_NAME} APPEND PROPERTY LINK_DEPENDS ${CMAKE_SOURCE_DIR}/tools/patch_ryujinx_mrs.py)
    nx_generate_nacp(OUTPUT ${PROJECT_NAME}.nacp NAME "${NACP_NAME}" AUTHOR "${NACP_AUTHOR}" VERSION "${NACP_VERSION}")
    set(WORMHOLE_NRO_NAME "${PROJECT_NAME}" CACHE STRING "File name of the NRO, without extension")
    nx_create_nro(${PROJECT_NAME}
        OUTPUT ${WORMHOLE_NRO_NAME}.nro
        ICON ${CMAKE_SOURCE_DIR}/icon.jpg
        NACP ${PROJECT_NAME}.nacp
        ROMFS ${CMAKE_SOURCE_DIR}/romfs
    )
else()
    find_package(PkgConfig REQUIRED)
    pkg_check_modules(SDL2 REQUIRED IMPORTED_TARGET sdl2)
    pkg_check_modules(ZZIP REQUIRED IMPORTED_TARGET zziplib)
    pkg_check_modules(FFI REQUIRED IMPORTED_TARGET libffi)
    pkg_check_modules(OPENAL REQUIRED IMPORTED_TARGET openal)
    find_package(ZLIB REQUIRED)
    find_package(Threads REQUIRED)
    target_include_directories(${PROJECT_NAME} PRIVATE src/native/glad/include)
    target_link_libraries(${PROJECT_NAME} PRIVATE
        PkgConfig::SDL2 PkgConfig::ZZIP PkgConfig::FFI PkgConfig::OPENAL ZLIB::ZLIB Threads::Threads ${CMAKE_DL_LIBS}
    )
endif()
