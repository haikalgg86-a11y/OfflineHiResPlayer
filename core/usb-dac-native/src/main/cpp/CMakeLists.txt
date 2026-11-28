cmake_minimum_required(VERSION 3.22.1)
project(usbdac LANGUAGES CXX)

add_library(usbdac SHARED
    jni_bridge.cpp
    uac_descriptor_parser.cpp
    usbfs_iso_engine.cpp
    pcm_packer.cpp
)

find_library(log-lib log)

target_link_libraries(usbdac
    ${log-lib}
)
