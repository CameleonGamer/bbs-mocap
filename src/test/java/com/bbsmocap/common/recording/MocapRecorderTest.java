package com.bbsmocap.common.recording;

import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.devices.VirtualMocapDevice;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MocapRecorderTest {
    @Test
    void recordingStopsWhenTheDeviceDisconnects() {
        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        MocapRecorder recorder = new MocapRecorder(manager);
        VirtualMocapDevice device = new VirtualMocapDevice();
        manager.registerDevice(device);
        try {
            manager.setActiveDevice(device);
            manager.connectDevice(device.getDeviceId());
            assertTrue(device.calibrateEnvironment());
            assertTrue(recorder.start());
            manager.disconnectDevice(device.getDeviceId());
            assertFalse(recorder.isRecording());
        } finally {
            manager.unregisterDevice(device.getDeviceId());
            manager.removeListener(recorder);
        }
    }
}
