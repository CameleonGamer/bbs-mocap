package com.bbsmocap.common.devices;

import java.util.HashMap;
import java.util.Map;

/**
 * Device configuration container.
 * Stores device-specific settings and options.
 */
public class DeviceConfig {

    private final Map<String, Object> options;

    public DeviceConfig() {
        this.options = new HashMap<>();
    }

    public void set(String key, Object value) {
        this.options.put(key, value);
    }

    public Object get(String key) {
        return this.options.get(key);
    }

    public Object get(String key, Object defaultValue) {
        return this.options.getOrDefault(key, defaultValue);
    }

    public boolean has(String key) {
        return this.options.containsKey(key);
    }

    public void remove(String key) {
        this.options.remove(key);
    }

    public String getString(String key, String defaultValue) {
        Object value = this.options.get(key);
        return value instanceof String ? (String) value : defaultValue;
    }

    public int getInt(String key, int defaultValue) {
        Object value = this.options.get(key);
        return value instanceof Number ? ((Number) value).intValue() : defaultValue;
    }

    public float getFloat(String key, float defaultValue) {
        Object value = this.options.get(key);
        return value instanceof Number ? ((Number) value).floatValue() : defaultValue;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        Object value = this.options.get(key);
        return value instanceof Boolean ? (Boolean) value : defaultValue;
    }

    public Map<String, Object> getAll() {
        return new HashMap<>(this.options);
    }

    public void clear() {
        this.options.clear();
    }
}
