package com.bbsmocap.common;

import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.BBSMod;
import mchorse.bbs_mod.api.AddonContext;
import mchorse.bbs_mod.api.BBSAddonMod;
import mchorse.bbs_mod.api.Subscribe;
import mchorse.bbs_mod.api.events.RegisterSettingsEvent;
import mchorse.bbs_mod.api.events.RegisterSourcePacksEvent;
import mchorse.bbs_mod.resources.packs.InternalAssetsSourcePack;
import mchorse.bbs_mod.settings.Settings;
import mchorse.bbs_mod.settings.values.base.BaseValue;
import mchorse.bbs_mod.settings.values.core.ValueString;
import mchorse.bbs_mod.settings.values.numeric.ValueBoolean;
import mchorse.bbs_mod.settings.values.numeric.ValueFloat;
import mchorse.bbs_mod.settings.values.numeric.ValueInt;
import mchorse.bbs_mod.ui.utils.icons.Icons;

/**
 * BBS Motion Capture Addon - Common Side (BBS CML 3.0 API v2, dedicated-server safe).
 */
public class BBSMocapAddon implements BBSAddonMod {

    public static final String MOD_ID = "bbsmocap";

    private static BBSMocapAddon instance;
    private static volatile Settings moduleSettings;
    private static volatile String aiEngineFallback = "auto";
    private static volatile boolean floorDetectionFallback = true;
    private static volatile boolean groundLockFallback = true;

    public BBSMocapAddon() {
        instance = this;
    }

    public static BBSMocapAddon getInstance() {
        return instance;
    }

    @Override
    public int requiredApiVersion() {
        return 1;
    }

    @Override
    public void initialize(AddonContext context) {
        instance = this;
    }

    @Subscribe
    public void registerSettings(RegisterSettingsEvent event) {
        moduleSettings = event.register(Icons.PROCESSOR, MOD_ID, BBSMod.getSettingsPath(MOD_ID + ".json"), (builder) -> {
            builder.category(MOD_ID);
            builder.getBoolean("enabled", true);
            builder.getBoolean("show_stats", false);
            builder.getBoolean("enable_virtual_device", false);
            builder.getBoolean("floor_detection", true);
            builder.getBoolean("ground_lock", true);
            builder.getString("ai_engine", "auto");
            builder.getFloat("smoothing", 0.55f, 0.0f, 0.95f);
            builder.getInt("default_fps", 30, 10, 60);
            builder.getInt("smartphone_port", 8443, 1024, 65535);
        });
    }

    @Subscribe
    public void registerSourcePacks(RegisterSourcePacksEvent event) {
        event.register(new InternalAssetsSourcePack(MOD_ID, "assets/" + MOD_ID, getClass()));
    }

    public MocapDeviceManager getDeviceManager() {
        return MocapDeviceManager.getInstance();
    }

    public static boolean isEnabled() {
        return getBooleanSetting("enabled", true);
    }

    public static boolean isShowStatsEnabled() {
        return getBooleanSetting("show_stats", false);
    }

    public static boolean isVirtualDeviceEnabled() {
        return getBooleanSetting("enable_virtual_device", false);
    }

    public static float getSmoothing() {
        return getFloatSetting("smoothing", 0.55f);
    }

    public static int getDefaultFps() {
        return getIntSetting("default_fps", 30);
    }

    public static int getSmartphonePort() {
        return getIntSetting("smartphone_port", 8443);
    }

    public static String getAiEngine() {
        return getStringSetting("ai_engine", aiEngineFallback);
    }

    public static void setAiEngine(String engine) {
        if (engine == null || engine.isBlank()) {
            engine = "auto";
        }
        aiEngineFallback = engine;
        if (instance == null) {
            return;
        }
        try {
            Settings settings = moduleSettings;
            if (settings != null) {
                BaseValue value = settings.get(MOD_ID, "ai_engine");
                if (value instanceof ValueString strVal) {
                    strVal.set(engine);
                    settings.saveLater();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isFloorDetectionEnabled() {
        return getBooleanSetting("floor_detection", floorDetectionFallback);
    }

    public static void setFloorDetectionEnabled(boolean enabled) {
        floorDetectionFallback = enabled;
        if (instance == null) {
            return;
        }
        try {
            Settings settings = moduleSettings;
            if (settings != null) {
                BaseValue value = settings.get(MOD_ID, "floor_detection");
                if (value instanceof ValueBoolean boolVal) {
                    boolVal.set(enabled);
                    settings.saveLater();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isGroundLockEnabled() {
        return getBooleanSetting("ground_lock", groundLockFallback);
    }

    public static void setGroundLockEnabled(boolean enabled) {
        groundLockFallback = enabled;
        if (instance == null) {
            return;
        }
        try {
            Settings settings = moduleSettings;
            if (settings != null) {
                BaseValue value = settings.get(MOD_ID, "ground_lock");
                if (value instanceof ValueBoolean boolVal) {
                    boolVal.set(enabled);
                    settings.saveLater();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String getStringSetting(String key, String fallback) {
        if (instance == null) {
            return fallback;
        }
        try {
            Settings settings = moduleSettings;
            if (settings == null) {
                return fallback;
            }
            BaseValue value = settings.get(MOD_ID, key);
            return value instanceof ValueString ? ((ValueString) value).get() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean getBooleanSetting(String key, boolean fallback) {
        if (instance == null) {
            return fallback;
        }
        try {
            Settings settings = moduleSettings;
            if (settings == null) {
                return fallback;
            }
            BaseValue value = settings.get(MOD_ID, key);
            return value instanceof ValueBoolean ? ((ValueBoolean) value).get() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static float getFloatSetting(String key, float fallback) {
        if (instance == null) {
            return fallback;
        }
        try {
            Settings settings = moduleSettings;
            if (settings == null) {
                return fallback;
            }
            BaseValue value = settings.get(MOD_ID, key);
            return value instanceof ValueFloat ? ((ValueFloat) value).get() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static int getIntSetting(String key, int fallback) {
        if (instance == null) {
            return fallback;
        }
        try {
            Settings settings = moduleSettings;
            if (settings == null) {
                return fallback;
            }
            BaseValue value = settings.get(MOD_ID, key);
            return value instanceof ValueInt ? ((ValueInt) value).get() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
