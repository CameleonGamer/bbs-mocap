package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapPose;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central manager for all detected motion capture devices.
 * Enforces the single-active-device invariant and notifies UI/retargeting listeners.
 */
public class MocapDeviceManager {

    private static MocapDeviceManager instance;

    private final Map<String, MocapDevice> devices = new ConcurrentHashMap<>();
    private final List<DeviceListener> listeners = new CopyOnWriteArrayList<>();
    private volatile MocapDevice activeDevice;

    private MocapDeviceManager() {}

    public static synchronized MocapDeviceManager getInstance() {
        if (instance == null) {
            instance = new MocapDeviceManager();
        }
        return instance;
    }

    public synchronized void setActiveDevice(MocapDevice device) {
        if (this.activeDevice == device) {
            return;
        }
        if (this.activeDevice != null && this.activeDevice.isConnected()) {
            this.disconnectDevice(this.activeDevice.getDeviceId());
        }
        this.activeDevice = device;
        this.notifyActiveDeviceChanged(device);
    }

    public MocapDevice getActiveDevice() {
        return this.activeDevice;
    }

    public void registerDevice(MocapDevice device) {
        MocapDevice prev = this.devices.put(device.getDeviceId(), device);
        if (prev == null) {
            this.notifyDeviceAdded(device);
            if (this.activeDevice == null) {
                this.setActiveDevice(device);
            }
        }
    }

    public void unregisterDevice(String deviceId) {
        MocapDevice device = this.devices.remove(deviceId);
        if (device != null) {
            if (device.isConnected()) {
                device.disconnect();
                this.notifyDeviceDisconnected(device);
            }
            if (this.activeDevice == device) {
                this.activeDevice = null;
                this.notifyActiveDeviceChanged(null);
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

    public List<MocapDevice> getAllDevicesSorted() {
        List<MocapDevice> list = new ArrayList<>(this.devices.values());
        list.sort((a, b) -> {
            int cat = Integer.compare(a.getCategory().ordinal(), b.getCategory().ordinal());
            return cat != 0 ? cat : a.getDeviceName().compareToIgnoreCase(b.getDeviceName());
        });
        return list;
    }

    public boolean connectDevice(String deviceId) {
        MocapDevice device = this.devices.get(deviceId);
        if (device == null) {
            return false;
        }

        // Only one device can be used at a time
        for (MocapDevice other : this.devices.values()) {
            if (other != device && other.isConnected()) {
                other.disconnect();
                this.notifyDeviceDisconnected(other);
            }
        }

        this.activeDevice = device;
        boolean success = device.connect();
        if (success) {
            this.notifyDeviceConnected(device);
            this.notifyActiveDeviceChanged(device);
        }
        return success;
    }

    public void disconnectDevice(String deviceId) {
        MocapDevice device = this.devices.get(deviceId);
        if (device != null && (device.isConnected() || device.getStatus() == MocapDevice.DeviceStatus.CONNECTING)) {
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

    public void pollActiveDevice() {
        MocapDevice device = this.activeDevice;
        if (device == null || !device.isStreaming()) {
            return;
        }

        MocapPose pose = device.pollData();
        if (pose != null && device.canTransmitMotion()) {
            this.notifyDataReceived(device, pose);
        }
    }

    public void pushCapturedPose(MocapDevice device, MocapPose pose) {
        if (device == this.activeDevice && pose != null && device.canTransmitMotion()) {
            this.notifyDataReceived(device, pose);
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

    private void notifyActiveDeviceChanged(MocapDevice device) {
        for (DeviceListener listener : this.listeners) {
            listener.onActiveDeviceChanged(device);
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
        default void onActiveDeviceChanged(MocapDevice device) {}
        default void onDataReceived(MocapDevice device, MocapPose pose) {}
    }
}
