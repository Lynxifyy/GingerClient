file(GLOB LUAU_VM_SRC ${CMAKE_CURRENT_SOURCE_DIR}/VM/src/*.cpp)
file(GLOB LUAU_COMPILER_SRC ${CMAKE_CURRENT_SOURCE_DIR}/Compiler/src/*.cpp)
file(GLOB LUAU_AST_SRC ${CMAKE_CURRENT_SOURCE_DIR}/Ast/src/*.cpp)

add_library(luau STATIC
    ${LUAU_VM_SRC}
    ${LUAU_COMPILER_SRC}
    ${LUAU_AST_SRC}
)
target_include_directories(luau PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/Common/include
    ${CMAKE_CURRENT_SOURCE_DIR}/Ast/include
    ${CMAKE_CURRENT_SOURCE_DIR}/Compiler/include
    ${CMAKE_CURRENT_SOURCE_DIR}/VM/include
)
target_compile_features(luau PUBLIC cxx_std_17)
set_target_properties(luau PROPERTIES POSITION_INDEPENDENT_CODE ON)
if(ANDROID)
    # Roblox's own VM runs with the same knobs: no API checking in release.
    target_compile_definitions(luau PUBLIC LUAU_NOINLINE=1)
endif()
target_compile_options(luau PRIVATE -w)
