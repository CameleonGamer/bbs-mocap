package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapPose;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages all motion capture devices.
 * Handles device registration, connection, and data polling.
 */
public class MocapDeviceManager {

    private static MocapDeviceManager instance;

    private final Map<String, MocapDevice> devices;
    private final List<DeviceListener> listeners;
    private MocapDevice activeDevice;

    private MocapDeviceManager() {
        this.devices = new ConcurrentHashMap<>();
        this.listeners = new ArrayList<>();
    }

    public static MocapDeviceManager getInstance() {
        if (instance == null) {
            instance = new MocapDeviceManager();
        }
        return instance;
    }

    /**
     * Select the active device. Only one device can be used at a time.
     */
    public void setActiveDevice(MocapDevice device) {
        this.activeDevice = device;
    }

    public MocapDevice getActiveDevice() {
        return this.activeDevice;
    }

    public void registerDevice(MocapDevice device) {
        this.devices.put(device.getDeviceId(), device);
        this.notifyDeviceAdded(device);
    }

    public void unregisterDevice(String deviceId) {
        MocapDevice device = this.devices.remove(deviceId);
        if (device != null) {
            if (device.isConnected()) {
                device.disconnect();
            }
            this.notifyDeviceRemoved(device);
        }
    }

    public MocapDevice getDevice(String deviceId) {
        return this.devices.get(deviceId);
    }

    public Collection<MocapDevice> getAllDevices() {
        return this.devices.values();
    }

    public List<MocapDevice> getConnectedDevices() {
        List<MocapDevice> connected = new ArrayList<>();
        for (MocapDevice device : this.devices.values()) {
            if (device.isConnected()) {
                connected.add(device);
            }
        }
        return connected;
    }

    public boolean connectDevice(String deviceId) {
        MocapDevice device = this.devices.get(deviceId);
        if (device == null) {
            return false;
        }

        boolean success = device.connect();
        if (success) {
            this.notifyDeviceConnected(device);
        }
        return success;
    }

    public void disconnectDevice(String deviceId) {
        MocapDevice device = this.devices.get(deviceId);
        if (device != null && device.isConnected()) {
            device.disconnect();
            this.notifyDeviceDisconnected(device);
        }
    }

    public void disconnectAll() {
        for (MocapDevice device : this.devices.values()) {
            if (device.isConnected()) {
                device.disconnect();
                this.notifyDeviceDisconnected(device);
            }
        }
    }

    public void pollAllDevices() {
        for (MocapDevice device : this.devices.values()) {
            if (device.isStreaming()) {
                MocapPose pose = device.pollData();
                if (pose != null) {
                    this.notifyDataReceived(device, pose);
                }

                if (device.hasTimedOut()) {
                    device.disconnect();
                    this.notifyDeviceDisconnected(device);
                }
            }
        }
    }

    public void addListener(DeviceListener listener) {
        if (!this.listeners.contains(listener)) {
            this.listeners.add(listener);
        }
    }

    public void removeListener(DeviceListener listener) {
        this.listeners.remove(listener);
    }

    private void notifyDeviceAdded(MocapDevice device) {
        for (DeviceListener listener : this.listeners) {
            listener.onDeviceAdded(device);
        }
    }

    private void notifyDeviceRemoved(MocapDevice device) {
        for (DeviceListener listener : this.listeners) {
            listener.onDeviceRemoved(device);
        }
    }

    private void notifyDeviceConnected(MocapDevice device) {
        for (DeviceListener listener : this.listeners) {
            listener.onDeviceConnected(device);
        }
    }

    private void notifyDeviceDisconnected(MocapDevice device) {
        for (DeviceListener listener : this.listeners) {
            listener.onDeviceDisconnected(device);
        }
    }

    private void notifyDataReceived(MocapDevice device, MocapPose pose) {
        for (DeviceListener listener : this.listeners) {
            listener.onDataReceived(device, pose);
        }
    }

    public interface DeviceListener {
        default void onDeviceAdded(MocapDevice device) {}
        default void onDeviceRemoved(MocapDevice device) {}
        default void onDeviceConnected(MocapDevice device) {}
        default void onDeviceDisconnected(MocapDevice device) {}
        default void onDataReceived(MocapDevice device, MocapPose pose) {}
    }
}
