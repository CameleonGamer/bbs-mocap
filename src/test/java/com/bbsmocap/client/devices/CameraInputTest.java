package com.bbsmocap.client.devices;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CameraInputTest {
    @TempDir Path dir;

    @Test
    void linuxNamesKeepTheirIndexWhenOneIsMissing() throws Exception {
        for (int i : new int[] {0, 2}) {
            Files.createDirectories(this.dir.resolve("video" + i));
            Files.writeString(this.dir.resolve("video" + i).resolve("name"), "Cam" + i + "\n");
        }
        List<String> names = WebcamScanner.readLinuxDeviceNames(this.dir);
        assertEquals(List.of("Cam0", "Camera 1", "Cam2"), names.subList(0, 3));
    }

    @Test
    void depthIsMirroredRowByRow() {
        assertArrayEquals(new short[] {3, 2, 1, 6, 5, 4},
            VideoCaptureDeviceBase.mirrorDepth(new short[] {1, 2, 3, 4, 5, 6}, 3, 2));
    }
}
