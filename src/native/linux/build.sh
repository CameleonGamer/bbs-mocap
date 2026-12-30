#!/bin/bash
set -e
NATIVE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$NATIVE_DIR/build"
mkdir -p "$BUILD_DIR"

gcc -shared -fPIC -O2 \
    -I/usr/include/libusb-1.0 \
    -I/usr/include/libfreenect \
    -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/linux" \
    "$NATIVE_DIR/kinect_native.c" \
    -o "$BUILD_DIR/libbbs_freenect.so" \
    -lfreenect -lusb-1.0 -lpthread

echo "Build complete: $BUILD_DIR/libbbs_freenect.so"
