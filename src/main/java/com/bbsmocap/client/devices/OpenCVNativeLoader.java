package com.bbsmocap.client.devices;

import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.opencv_java;

/**
 * Loads the OpenCV JNI binding library (opencv_java.dll) before any
 * org.opencv.* class is used. Without this, native calls throw
 * UnsatisfiedLinkError.
 */
public class OpenCVNativeLoader {

    private static volatile boolean loaded;

    public static void load() {
        if (loaded) {
            return;
        }

        synchronized (OpenCVNativeLoader.class) {
            if (loaded) {
                return;
            }

            try {
                Loader.load(opencv_java.class);
                System.out.println("[bbsmocap] OpenCV natives loaded");
            } catch (Exception e) {
                System.err.println("[bbsmocap] Failed to load OpenCV natives: " + e);
            }

            loaded = true;
        }
    }
}
