cmake_minimum_required(VERSION 3.22)
project(ginger_core LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

# ---- pure (host-testable) core ------------------------------------------------
add_library(ginger_core_pure STATIC
    src/log.cpp
    src/inject/elf.cpp
    src/inject/maps.cpp
    src/inject/trampoline.cpp
    src/inject/injector.cpp
    src/gfx/post_process.cpp
    src/perf/thermal.cpp
    src/perf/frame_pacer.cpp
)
target_include_directories(ginger_core_pure PUBLIC include src)
target_compile_options(ginger_core_pure PRIVATE -Wall -Wextra -Wpedantic)
if(ANDROID)
    # Compile the real GLES post-process backend into the shared library.
    target_compile_definitions(ginger_core_pure PUBLIC GINGER_HAVE_GLES=1)
endif()
if(CMAKE_CXX_COMPILER_ID MATCHES "Clang|GNU")
    target_compile_options(ginger_core_pure PRIVATE -Werror=return-type)
endif()

# ---- engine (wraps the Rust ABI) ---------------------------------------------
add_library(ginger_core STATIC src/engine.cpp)
target_link_libraries(ginger_core PUBLIC ginger_core_pure)
target_include_directories(ginger_core PUBLIC include src)

option(GINGER_WITH_RUST "Build and link the Rust preloader staticlib (host only)" ON)
if(GINGER_WITH_RUST AND NOT ANDROID)
    find_program(CARGO_EXECUTABLE cargo HINTS "$ENV{HOME}/.cargo/bin")
    if(CARGO_EXECUTABLE)
        set(RUST_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../ginger_preloader")
        set(RUST_LIB "${RUST_DIR}/target/release/libginger_preloader.a")
        file(GLOB_RECURSE RUST_SOURCES CONFIGURE_DEPENDS "${RUST_DIR}/src/*.rs")
        add_custom_command(
            OUTPUT "${RUST_LIB}"
            COMMAND "${CARGO_EXECUTABLE}" build --release --manifest-path "${RUST_DIR}/Cargo.toml"
            WORKING_DIRECTORY "${RUST_DIR}"
            DEPENDS ${RUST_SOURCES} "${RUST_DIR}/Cargo.toml"
            COMMENT "Building Rust preloader (release)"
            VERBATIM
        )
        add_custom_target(ginger_preloader_rust DEPENDS "${RUST_LIB}")
        add_library(ginger_preloader STATIC IMPORTED)
        set_target_properties(ginger_preloader PROPERTIES IMPORTED_LOCATION "${RUST_LIB}")
        add_dependencies(ginger_preloader ginger_preloader_rust)
        target_link_libraries(ginger_core PUBLIC ginger_preloader)
        find_package(Threads REQUIRED)
        target_link_libraries(ginger_core PUBLIC Threads::Threads ${CMAKE_DL_LIBS} m)
    else()
        message(WARNING "cargo not found; ginger_core will not link the preloader")
        set(GINGER_WITH_RUST OFF)
    endif()
endif()

# ---- Android shared library ---------------------------------------------------
if(ANDROID)
    # The Rust half ships separately as libginger_preloader.so (cargo-ndk) and is
    # resolved at runtime with dlopen, so this build does not link it.
    add_library(ginger SHARED src/engine.cpp src/jni/bridge.cpp)
    target_include_directories(ginger PRIVATE include src)
    target_link_libraries(ginger PRIVATE ginger_core_pure log android EGL GLESv3 dl)

    # Dear ImGui mod menu. Loaded by the injected payload, not by the launcher
    # process, so it is a separate .so with its own JNI surface.
    set(IMGUI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../third_party/imgui")
    if(EXISTS "${IMGUI_DIR}/imgui.cpp")
        add_library(ginger_menu SHARED
            src/menu/ginger_menu.cpp
            src/menu/ginger_blur.cpp
            src/menu/integration_android.cpp
            "${IMGUI_DIR}/imgui.cpp"
            "${IMGUI_DIR}/imgui_draw.cpp"
            "${IMGUI_DIR}/imgui_tables.cpp"
            "${IMGUI_DIR}/imgui_widgets.cpp"
            "${IMGUI_DIR}/backends/imgui_impl_opengl3.cpp"
            "${IMGUI_DIR}/backends/imgui_impl_android.cpp"
        )
        target_include_directories(ginger_menu PRIVATE "${IMGUI_DIR}" "${IMGUI_DIR}/backends" src/menu src)
        target_compile_definitions(ginger_menu PRIVATE IMGUI_IMPL_OPENGL_ES3)
        target_link_libraries(ginger_menu PRIVATE GLESv3 EGL android log)
    endif()
endif()

# ---- tests --------------------------------------------------------------------
# Host-only: the Android build produces the .so files the app packages.
if(NOT ANDROID)
enable_testing()

find_package(Threads REQUIRED)

add_executable(ginger_core_tests
    tests/test_main.cpp
    tests/test_elf.cpp
    tests/test_maps.cpp
    tests/test_trampoline.cpp
    tests/test_gfx.cpp
    tests/test_thermal.cpp
    tests/test_frame_pacer.cpp
    tests/test_log.cpp
    tests/test_touch_queue.cpp
)
target_link_libraries(ginger_core_tests PRIVATE ginger_core_pure Threads::Threads)
add_test(NAME ginger_core_pure COMMAND ginger_core_tests)

if(GINGER_WITH_RUST AND TARGET ginger_preloader)
    add_executable(ginger_engine_tests
        tests/test_main.cpp
        tests/test_engine.cpp
    )
    target_link_libraries(ginger_engine_tests PRIVATE ginger_core)
    add_test(NAME ginger_engine COMMAND ginger_engine_tests)
endif()
endif()
