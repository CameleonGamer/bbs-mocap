package com.bbsmocap.common.devices;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe device configuration container supporting generic camera settings
 * and device-specific controls.
 */
public class DeviceConfig {

    private final Map<String, Object> options = new ConcurrentHashMap<>();

    public void set(String key, Object value) {
        if (value == null) {
            this.options.remove(key);
        } else {
            this.options.put(key, value);
        }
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

    @SuppressWarnings("unchecked")
    public List<String> getStringList(String key) {
        Object value = this.options.get(key);
        if (value instanceof List<?>) {
            List<String> out = new ArrayList<>();
            for (Object item : (List<Object>) value) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return out;
        }
        return Collections.emptyList();
    }

    public Map<String, Object> getAll() {
        return new ConcurrentHashMap<>(this.options);
    }

    public void clear() {
        this.options.clear();
    }
}
