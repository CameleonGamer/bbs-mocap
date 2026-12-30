package com.bbsmocap.client.devices;

import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.opencv_java;

/**
 * Loads the OpenCV JNI binding library (opencv_java.dll) before any
 * org.opencv.* class is used. Without this, native calls throw
 * UnsatisfiedLinkError.
 */
public class OpenCVNativeLoader {

    private static Boolean result;

    /**
     * @return false when OpenCV is unusable on this machine (e.g. a missing system library);
     *         the outcome is remembered, as a failed native load cannot be retried in the same JVM
     */
    public static synchronized boolean load() {
        if (result == null) {
            try {
                Loader.load(opencv_java.class);
                System.out.println("[bbsmocap] OpenCV natives loaded");
                result = true;
            } catch (Exception | LinkageError e) {
                System.err.println("[bbsmocap] Failed to load OpenCV natives: " + e);
                result = false;
            }
        }
        return result;
    }
}
