#!/bin/bash
set -e
NATIVE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$NATIVE_DIR/build"
mkdir -p "$BUILD_DIR"

gcc -shared -fPIC -O2 \
    -I/opt/homebrew/include -I/usr/local/include \
    -I/opt/homebrew/include/libfreenect -I/usr/local/include/libfreenect \
    -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/darwin" \
    "$NATIVE_DIR/kinect_native.c" \
    -o "$BUILD_DIR/libbbs_freenect.dylib" \
    -L/opt/homebrew/lib -L/usr/local/lib -lfreenect -lusb-1.0 -lpthread

echo "Build complete: $BUILD_DIR/libbbs_freenect.dylib"
