package com.bbsmocap.client;

import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.devices.VirtualMocapDevice;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorldExitTest {

    /** Au menu principal, plus d'interface pour couper une webcam : quitter le monde doit le faire. */
    @Test
    void leavingTheWorldDisconnectsTheSources() {
        VirtualMocapDevice device = new VirtualMocapDevice();
        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        manager.registerDevice(device);
        BBSMocapClientAddon.disconnectOnWorldExit(manager, true);
        device.connect();
        assertTrue(device.isConnected());
        BBSMocapClientAddon.disconnectOnWorldExit(manager, true);
        assertTrue(device.isConnected());
        BBSMocapClientAddon.disconnectOnWorldExit(manager, false);
        assertFalse(device.isConnected());

        BBSMocapClientAddon.disconnectOnWorldExit(manager, true);
        device.connect();
        BBSMocapClientAddon.disconnectOnWorldExit(manager, true);
        assertTrue(device.isConnected(), "the next world starts normally");
        device.disconnect();
    }
}
