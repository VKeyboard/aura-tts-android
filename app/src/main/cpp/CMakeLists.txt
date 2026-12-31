cmake_minimum_required(VERSION 3.22.1)
project(aura_smile CXX)

add_library(aura_smile SHARED aura_smile.cpp)

add_library(smileapi SHARED IMPORTED)
set_target_properties(smileapi PROPERTIES
    IMPORTED_LOCATION ${CMAKE_CURRENT_SOURCE_DIR}/../../smile/jniLibs/${ANDROID_ABI}/libSMILEapi.so)

target_include_directories(aura_smile PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/include)
target_link_libraries(aura_smile smileapi log)
