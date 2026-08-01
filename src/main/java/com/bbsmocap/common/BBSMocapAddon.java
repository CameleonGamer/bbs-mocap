package com.bbsmocap.common;

import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.addons.BBSAddon;
import mchorse.bbs_mod.events.Subscribe;
import mchorse.bbs_mod.events.register.RegisterSettingsEvent;
import mchorse.bbs_mod.events.register.RegisterSourcePacksEvent;
import mchorse.bbs_mod.resources.packs.InternalAssetsSourcePack;
import mchorse.bbs_mod.ui.utils.icons.Icons;

/**
 * BBS Motion Capture Addon - Server/Common Side
 */
public class BBSMocapAddon extends BBSAddon {

    public static final String MOD_ID = "bbsmocap";

    private static BBSMocapAddon instance;

    public BBSMocapAddon() {
        instance = this;
    }

    public static BBSMocapAddon getInstance() {
        return instance;
    }

    @Subscribe
    @Override
    protected void registerSettings(RegisterSettingsEvent event) {
        event.register(Icons.GEAR, "bbsmocap", (builder) -> {
            builder.getBoolean("enabled", true);
            builder.getBoolean("show_stats", false);
            builder.getFloat("smoothing", 0.5f, 0.0f, 1.0f);
            builder.getInt("buffer_size", 120, 10, 1000);
        });
    }

    @Subscribe
    @Override
    protected void registerSourcePacks(RegisterSourcePacksEvent event) {
        event.provider.register(new InternalAssetsSourcePack(MOD_ID, "assets/" + MOD_ID, getClass()));
    }

    public MocapDeviceManager getDeviceManager() {
        return MocapDeviceManager.getInstance();
    }
}
