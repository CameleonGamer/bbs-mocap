package com.bbsmocap.client.vision;

import com.bbsmocap.client.devices.OpenCVNativeLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentCalibrationTest {
    @BeforeAll static void load() { OpenCVNativeLoader.load(); }

    private static Mat gray(int w, int h) { return new Mat(h, w, CvType.CV_8UC3, new Scalar(200, 200, 200)); }

    private static int feedUntilCaptured(EnvironmentCalibration c, Mat frame) {
        int n = 0;
        while (!c.isCaptured() && n < 50) { c.feedCalibrationFrame(frame, null); n++; }
        return n;
    }

    @Test
    void resolutionChangeDuringCaptureRestartsTheAverage() {
        EnvironmentCalibration c = new EnvironmentCalibration();
        c.beginCapture();
        for (int i = 0; i < 6; i++) c.feedCalibrationFrame(gray(320, 240), null);
        Mat frame = gray(640, 480);
        feedUntilCaptured(c, frame);
        Mat mask = new Mat();
        c.computeForegroundMask(frame, null, mask);
        assertEquals(0, Core.countNonZero(mask), "a static scene must have no foreground");
    }

    @Test
    void staticSceneHasNoForeground() {
        EnvironmentCalibration c = new EnvironmentCalibration();
        c.beginCapture();
        Mat frame = gray(320, 240);
        feedUntilCaptured(c, frame);
        Mat mask = new Mat();
        c.computeForegroundMask(frame, null, mask);
        assertEquals(0, Core.countNonZero(mask));
    }
}
