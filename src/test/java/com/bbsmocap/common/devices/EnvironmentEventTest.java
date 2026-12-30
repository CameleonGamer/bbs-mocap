package com.bbsmocap.common.devices;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentEventTest {

    private static List<Integer> pollFor(MocapDevice device, long ms) throws Exception {
        List<Integer> events = new ArrayList<>();
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            int e = device.pollEnvironmentEvent();
            if (e != MocapDevice.ENV_EVENT_NONE) events.add(e);
            Thread.sleep(5);
        }
        return events;
    }

    /** Capture factice de 150 ms, comme VideoCaptureDeviceBase : captured passe à false puis à true. */
    private static VirtualMocapDevice slowDevice() {
        VirtualMocapDevice device = new VirtualMocapDevice() {
            @Override public boolean calibrateEnvironment() {
                try { Thread.sleep(50); this.environmentCaptured = false; Thread.sleep(100); } catch (InterruptedException e) { return false; }
                this.environmentCaptured = true;
                return true;
            }
        };
        device.connect();
        return device;
    }

    private static long count(List<Integer> events, int e) { return events.stream().filter(x -> x == e).count(); }

    @Test
    void countdownEmitsEachTransitionOnce() throws Exception {
        VirtualMocapDevice device = slowDevice();
        device.startEnvironmentCaptureWithDelay(1);
        List<Integer> events = pollFor(device, 1500);
        assertEquals(1, count(events, MocapDevice.ENV_EVENT_CAPTURE_STARTED), events.toString());
        assertEquals(1, count(events, MocapDevice.ENV_EVENT_CAPTURE_FINISHED), events.toString());
    }

    @Test
    void recaptureDoesNotReportFinishedBeforeItStarts() throws Exception {
        VirtualMocapDevice device = slowDevice();
        device.startEnvironmentCaptureWithDelay(0);
        pollFor(device, 400);
        device.startEnvironmentCaptureWithDelay(0);
        List<Integer> events = pollFor(device, 400);
        assertEquals(List.of(MocapDevice.ENV_EVENT_CAPTURE_STARTED, MocapDevice.ENV_EVENT_CAPTURE_FINISHED), events);
    }
}
