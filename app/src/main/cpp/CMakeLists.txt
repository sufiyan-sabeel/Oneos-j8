cmake_minimum_required(VERSION 3.18)
project(j8probe C)

# One small library, built for every ABI the app ships. armeabi-v7a is the one
# the Galaxy J8 loads; arm64-v8a is built too so the same APK runs on a 64-bit
# phone, which makes the diagnostic useful beyond this one device.
add_library(j8probe SHARED j8probe.c)

target_compile_options(j8probe PRIVATE
    -Wall -Wextra -Werror -O2 -fvisibility=hidden)

# Nothing here links against liblog or libandroid: the probe is pure libc, so it
# has no dependency that could be missing on an old vendor image.
target_link_libraries(j8probe PRIVATE log)
