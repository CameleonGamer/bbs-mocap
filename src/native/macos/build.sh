#!/bin/bash
# Build script for Kinect native library on macOS
# Requires: libfreenect (via Homebrew: brew install libfreenect)

NATIVE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$NATIVE_DIR/build"

mkdir -p "$BUILD_DIR"

gcc -shared -fPIC \
    -I/usr/local/include/libusb-1.0 \
    -I/usr/local/include/freenect \
    -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/darwin" \
    "$NATIVE_DIR/kinect_native.c" \
    -o "$BUILD_DIR/libfreenect.dylib" \
    -L/usr/local/lib -lfreenect -lusb-1.0

echo "Build complete: $BUILD_DIR/libfreenect.dylib"
