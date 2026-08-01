# Kinect Native Library Installation

This mod supports Microsoft Kinect (Xbox 360) for motion capture using libfreenect.

## Quick Start (Virtual Webcam - Recommended for Testing)

1. Download and install **NiVirtualCam**: https://github.com/falahati/NiVirtualCam/releases
2. Install OpenNI 2 (included in NiVirtualCam package)
3. Connect your Kinect
4. The Kinect will appear as a standard webcam - use `WebcamMocapDevice`

## Native Support (Full Features)

For full Kinect support (RGB + Depth + Motor control), compile the native library:

### Windows

**Prerequisites:**
- Visual Studio Build Tools (C++ compiler)
- libfreenect: https://github.com/OpenKinect/libfreenect
- libusb-1.0: http://libusb.info

**Install drivers:**
1. Download Zadig: http://zadig.akeo.ie
2. Connect Kinect
3. In Zadig, select "Xbox NUI Motor" and install `libusbK` driver
4. Repeat for "Xbox NUI Camera"

**Build:**
```cmd
cd src\native\windows
build.bat
```

Copy `build\freenect.dll` to:
- `run/natives/windows/` (development)
- Or bundle in mod jar under `natives/windows/`

### Linux (Ubuntu/Debian)

**Install dependencies:**
```bash
sudo apt-get install libfreenect-dev libusb-1.0-0-dev build-essential
```

**Build:**
```bash
cd src/native/linux
chmod +x build.sh
./build.sh
```

Copy `build/libfreenect.so` to `run/natives/linux/`

### macOS

**Install dependencies:**
```bash
brew install libfreenect
```

**Build:**
```bash
cd src/native/macos
chmod +x build.sh
./build.sh
```

Copy `build/libfreenect.dylib` to `run/natives/macos/`

## Verifying Installation

When the mod loads, check logs for:
```
[bbsmocap] Kinect native library loaded
[bbsmocap] Kinect detected and registered
```

If you see:
```
[bbsmocap] Kinect native library not found
```

The native library is missing or not in the library path.

## Troubleshooting

### Windows: "UnsatisfiedLinkError: no freenect in java.library.path"

1. Ensure `freenect.dll` is in `run/natives/windows/`
2. Or add to system PATH: `C:\Program Files\libfreenect\bin`
3. Or set VM argument: `-Djava.library.path=path/to/dll`

### Linux: Permission denied

Add udev rules:
```bash
sudo cp /usr/share/doc/libfreenect-dev/udev.rules /etc/udev/rules.d/99-kinect.rules
sudo udevadm control --reload-rules
```

### macOS: Library not loaded

Install via Homebrew and link:
```bash
brew install libfreenect
brew link libfreenect
```

## Features

- ✅ RGB video stream (640x480)
- ✅ Motor tilt control (-27° to +27°)
- ✅ LED control
- ⏳ Depth stream (planned)
- ⏳ Skeleton tracking from depth (planned)

## Alternative: Use Virtual Webcam

If you only need basic RGB capture, use NiVirtualCam (no compilation required):
1. Install NiVirtualCam
2. Kinect appears as standard webcam
3. Use `WebcamMocapDevice` in the mod

This works immediately on all platforms without native compilation.
