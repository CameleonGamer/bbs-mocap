package com.bbsmocap.client.devices;

import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.opencv_java;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Loads the OpenCV JNI binding library (opencv_java.dll) before any
 * org.opencv.* class is used. Without this, native calls throw
 * UnsatisfiedLinkError.
 */
public class OpenCVNativeLoader {

    /** Direct dependencies of libopencv_java.so 4.10 (readelf -d), in no particular order. */
    private static final String[] LINUX_MODULES = {
        "core", "imgproc", "imgcodecs", "videoio", "flann", "features2d", "calib3d", "dnn", "video", "objdetect",
        "ml", "photo", "plot", "phase_unwrapping", "tracking", "face", "bioinspired", "bgsegm", "aruco", "ximgproc",
        "xfeatures2d", "wechat_qrcode", "structured_light", "text", "img_hash", "dnn_superres", "xphoto"
    };

    private static Boolean result;

    /**
     * @return false when OpenCV is unusable on this machine (e.g. a missing system library);
     *         the outcome is remembered, as a failed native load cannot be retried in the same JVM
     */
    public static synchronized boolean load() {
        if (result == null) {
            result = loadAll() || loadWithoutHighgui();
            if (result) {
                System.out.println("[bbsmocap] OpenCV natives loaded");
            }
        }
        return result;
    }

    private static boolean loadAll() {
        try {
            Loader.load(opencv_java.class);
            return true;
        } catch (Exception | LinkageError e) {
            System.err.println("[bbsmocap] Failed to load OpenCV natives: " + e);
            return false;
        }
    }

    /**
     * JavaCPP insists on highgui, which needs GTK2 on Linux, although libopencv_java.so does not
     * depend on it and this addon never opens an OpenCV window.
     */
    private static boolean loadWithoutHighgui() {
        String platform = Loader.getPlatform();
        if (!platform.startsWith("linux")) {
            return false;
        }
        try {
            Loader.load(org.bytedeco.opencv.global.opencv_core.class);

            String dir = "/org/bytedeco/opencv/" + platform + "/";
            List<File> pending = new ArrayList<>();
            for (String module : LINUX_MODULES) {
                pending.add(extract(dir + "libopencv_" + module + ".so.410"));
            }
            // The bundled files cannot find each other, so each one loads once its dependencies are in memory
            UnsatisfiedLinkError lastError = null;
            int before;
            do {
                before = pending.size();
                for (Iterator<File> it = pending.iterator(); it.hasNext(); ) {
                    try {
                        System.load(it.next().getAbsolutePath());
                        it.remove();
                    } catch (UnsatisfiedLinkError e) {
                        lastError = e;
                    }
                }
            } while (!pending.isEmpty() && pending.size() < before);
            if (!pending.isEmpty()) {
                throw lastError;
            }
            System.load(extract(dir + "libopencv_java.so").getAbsolutePath());
            System.out.println("[bbsmocap] OpenCV loaded without highgui (GTK2 missing)");
            return true;
        } catch (Exception | LinkageError e) {
            System.err.println("[bbsmocap] OpenCV is unavailable: " + e);
            return false;
        }
    }

    private static File extract(String resource) throws IOException {
        File file = Loader.cacheResource(opencv_java.class, resource);
        if (file == null) {
            throw new IOException("Missing native resource " + resource);
        }
        return file;
    }
}
