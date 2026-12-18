cmake_minimum_required(VERSION 3.22.1)
project(fxnode)

add_library(native-lib SHARED src/main/cpp/native-lib.cpp)

# The prebuilt Node runtime (nodejs-mobile). CI puts it in app/libnode/bin/<abi>/libnode.so (see libnode.lock).
add_library(node SHARED IMPORTED)
set_target_properties(node PROPERTIES IMPORTED_LOCATION ${CMAKE_SOURCE_DIR}/libnode/bin/${ANDROID_ABI}/libnode.so)

find_library(log-lib log)
target_link_libraries(native-lib node ${log-lib})
