package com.bbsmocap.client;

import com.bbsmocap.client.devices.KinectScanner;
import com.bbsmocap.client.devices.WebcamScanner;
import com.bbsmocap.client.ui.panels.UIActorConfigPanel;
import com.bbsmocap.client.ui.panels.UIMocapConfigPanel;
import com.bbsmocap.client.ui.panels.UIMocapSetupPanel;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.addons.BBSClientAddon;
import mchorse.bbs_mod.events.Subscribe;
import mchorse.bbs_mod.events.register.RegisterDashboardPanelsEvent;
import mchorse.bbs_mod.events.register.RegisterL10nEvent;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.ui.utils.icons.Icons;

/**
 * BBS Motion Capture Addon - Client Side
 */
public class BBSMocapClientAddon extends BBSClientAddon {

    @Subscribe
    @Override
    protected void registerL10n(RegisterL10nEvent event) {
        event.l10n.registerOne((lang) -> new Link("bbsmocap", "strings/" + lang + ".json"));
    }

    @Subscribe
    @Override
    protected void registerDashboardPanels(RegisterDashboardPanelsEvent event) {
        event.dashboard.getPanels().registerPanel(
            new UIMocapSetupPanel(event.dashboard),
            L10n.lang("bbsmocap.setup.title"),
            Icons.CAMERA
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

        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        new MocapPoseApplier(manager, new MocapActorConfig());

        WebcamScanner.getInstance().start();
        KinectScanner.getInstance().start();
    }
}
