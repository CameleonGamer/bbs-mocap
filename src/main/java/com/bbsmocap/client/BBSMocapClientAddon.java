package com.bbsmocap.client;

import com.bbsmocap.client.devices.KinectScanner;
import com.bbsmocap.client.devices.VideoCaptureDeviceBase;
import com.bbsmocap.client.devices.WebcamScanner;
import com.bbsmocap.client.network.SmartphoneLanServer;
import com.bbsmocap.client.ui.film.MocapFilmIntegration;
import com.bbsmocap.client.ui.panels.UIActorConfigPanel;
import com.bbsmocap.client.ui.panels.UIMocapConfigPanel;
import com.bbsmocap.client.ui.panels.UIMocapSetupPanel;
import com.bbsmocap.common.MocapIcons;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.recording.MocapRecorder;
import mchorse.bbs_mod.api.AddonContext;
import mchorse.bbs_mod.api.BBSAddonMod;
import mchorse.bbs_mod.api.Subscribe;
import mchorse.bbs_mod.api.client.events.RegisterDashboardPanelsEvent;
import mchorse.bbs_mod.api.client.events.RegisterFilmInterfaceEvent;
import mchorse.bbs_mod.api.client.events.RegisterL10nEvent;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;

/**
 * BBS Motion Capture Addon - Client Entrypoint (BBS CML 3.0 API v2).
 */
public class BBSMocapClientAddon implements BBSAddonMod {

    private static boolean clientHooksRegistered;
    private static boolean wasInWorld;

    @Override
    public int requiredApiVersion() {
        return 1;
    }

    @Override
    public void shutdown(AddonContext context) {
        try {
            SmartphoneLanServer.getInstance().stop();
        } catch (Throwable ignored) {}
        try {
            WebcamScanner.getInstance().stop();
        } catch (Throwable ignored) {}
        try {
            KinectScanner.getInstance().stop();
        } catch (Throwable ignored) {}
        try {
            MocapDeviceManager manager = MocapDeviceManager.getInstance();
            manager.disconnectAll();
            // Let the native camera handles close before the JVM exits
            long deadline = System.currentTimeMillis() + 2500L;
            for (MocapDevice device : manager.getAllDevices()) {
                if (device instanceof VideoCaptureDeviceBase video) {
                    video.awaitWorkerEnd(deadline - System.currentTimeMillis());
                }
            }
        } catch (Throwable ignored) {}
    }

    @Subscribe
    public void registerL10n(RegisterL10nEvent event) {
        event.l10n.registerOne((lang) -> new Link("bbsmocap", "strings/" + lang + ".json"));
        event.l10n.registerOne((lang) -> new Link("bbsmocap", "strings/devices/" + lang + ".json"));
    }

    @Subscribe
    public void registerDashboardPanels(RegisterDashboardPanelsEvent event) {
        event.dashboard.getPanels().registerPanel(
            new UIMocapSetupPanel(event.dashboard),
            L10n.lang("bbsmocap.setup.title"),
            MocapIcons.MOCAP
        );

        event.dashboard.getPanels().registerPanel(
            new UIMocapConfigPanel(event.dashboard),
            L10n.lang("bbsmocap.config.title"),
            Icons.WRENCH
        );

        event.dashboard.getPanels().registerPanel(
            new UIActorConfigPanel(event.dashboard),
            L10n.lang("bbsmocap.actor.title"),
            Icons.USER
        );

        MocapPoseApplier.getInstance();
        MocapRecorder.getInstance();
        WebcamScanner.getInstance().start();
        KinectScanner.getInstance().start();
        com.bbsmocap.client.devices.VideoFileMocapDevice.ensureRegistered();
        SmartphoneLanServer.getInstance().start();

        if (!clientHooksRegistered) {
            clientHooksRegistered = true;
            ClientTickEvents.END_CLIENT_TICK.register((client) -> {
                MocapDeviceManager manager = MocapDeviceManager.getInstance();
                disconnectOnWorldExit(manager, client.world != null);
                manager.pollActiveDevice();
                tickEnvironmentFeedback(client, manager.getActiveDevice());
                MocapPoseApplier.getInstance().flushToActiveModel();
            });
        }
    }

    /** BBS drops its interface with the world: a camera left on could not be turned off from the main menu. */
    static void disconnectOnWorldExit(MocapDeviceManager manager, boolean inWorld) {
        if (wasInWorld && !inWorld) {
            manager.disconnectAll();
        }
        wasInWorld = inWorld;
    }

    private static void tickEnvironmentFeedback(MinecraftClient client, MocapDevice active) {
        if (active == null || client == null || client.getSoundManager() == null) {
            return;
        }
        int event = active.pollEnvironmentEvent();
        if (event == MocapDevice.ENV_EVENT_COUNTDOWN_TICK) {
            int secs = active.getEnvironmentCountdownSeconds();
            float pitch = secs <= 3 ? 1.25f : 0.9f;
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_HAT, pitch));
        } else if (event == MocapDevice.ENV_EVENT_CAPTURE_STARTED) {
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_BELL, 1.0f));
        } else if (event == MocapDevice.ENV_EVENT_CAPTURE_FINISHED) {
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_PLING, 1.5f));
        }
    }

    @Subscribe
    public void registerFilmInterface(RegisterFilmInterfaceEvent event) {
        MocapFilmIntegration.onRegisterFilmInterface(event);
    }
}
