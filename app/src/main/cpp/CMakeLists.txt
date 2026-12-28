cmake_minimum_required(VERSION 3.22.1)
project(waraqa_mnn LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(MNN_LIB_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}")
set(MNN_INC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/mnn_include")

add_library(mnn_prebuilt SHARED IMPORTED)
set_target_properties(mnn_prebuilt PROPERTIES
    IMPORTED_LOCATION "${MNN_LIB_DIR}/libMNN.so"
)

add_library(waraqa_mnn SHARED waraqa_mnn_jni.cpp)
target_include_directories(waraqa_mnn PRIVATE "${MNN_INC_DIR}")
target_link_libraries(waraqa_mnn mnn_prebuilt log)
