cmake_minimum_required(VERSION 3.22.1)
project(offlinedecoder LANGUAGES CXX)

add_library(offlinedecoder SHARED
    offline_decoder.cpp
)

find_library(log-lib log)

target_link_libraries(offlinedecoder
    ${log-lib}
)
