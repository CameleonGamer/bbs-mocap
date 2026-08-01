#!/bin/bash
# Build script for Kinect native library on Linux
# Requires: libfreenect-dev, libusb-1.0-0-dev, build-essential

NATIVE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$NATIVE_DIR/build"

mkdir -p "$BUILD_DIR"

gcc -shared -fPIC \
    -I/usr/include/libusb-1.0 \
    -I/usr/include/freenect \
    -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/linux" \
    "$NATIVE_DIR/kinect_native.c" \
    -o "$BUILD_DIR/libfreenect.so" \
    -lfreenect -lusb-1.0

echo "Build complete: $BUILD_DIR/libfreenect.so"
