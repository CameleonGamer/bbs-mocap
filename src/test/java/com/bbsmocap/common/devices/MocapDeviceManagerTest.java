package com.bbsmocap.common.devices;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MocapDeviceManagerTest {

    private static class Connecting extends VirtualMocapDevice {
        int disconnects;
        @Override public String getDeviceId() { return "test_connecting"; }
        @Override public boolean connect() { this.status = DeviceStatus.CONNECTING; return true; }
        @Override public void disconnect() { this.disconnects++; super.disconnect(); }
    }

    private final MocapDeviceManager manager = MocapDeviceManager.getInstance();
    private final Connecting device = new Connecting();

    @AfterEach void cleanup() {
        for (MocapDevice d : this.manager.getAllDevicesSorted()) this.manager.unregisterDevice(d.getDeviceId());
    }

    private void connecting() {
        this.manager.registerDevice(this.device);
        assertTrue(this.manager.connectDevice(this.device.getDeviceId()));
    }

    @Test void selectingAnotherDeviceStopsOneStillConnecting() {
        connecting();
        this.manager.setActiveDevice(new VirtualMocapDevice());
        assertEquals(1, this.device.disconnects);
    }

    @Test void connectingAnotherDeviceStopsOneStillConnecting() {
        connecting();
        VirtualMocapDevice other = new VirtualMocapDevice();
        this.manager.registerDevice(other);
        this.manager.connectDevice(other.getDeviceId());
        assertEquals(1, this.device.disconnects);
    }

    @Test void unregisteringStopsOneStillConnecting() {
        connecting();
        this.manager.unregisterDevice(this.device.getDeviceId());
        assertEquals(1, this.device.disconnects);
    }

    @Test void disconnectAllStopsOneStillConnecting() {
        connecting();
        this.manager.disconnectAll();
        assertEquals(1, this.device.disconnects);
    }
}
