package com.bbsmocap.client;

import com.bbsmocap.client.retarget.SkeletonRetargeter;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.MobForm;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.morphing.Morph;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.ui.forms.UIFormPalette;
import mchorse.bbs_mod.ui.framework.elements.IUIElement;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.utils.pose.Pose;
import net.minecraft.client.MinecraftClient;

/**
 * Transmits live 3D captured motion in real time to the active BBS rigged model
 * (selected Film Replay or open ModelForm in the Form Editor), using the shared
 * MocapActorConfig singleton.
 */
public class MocapPoseApplier implements MocapDeviceManager.DeviceListener {

    private static MocapPoseApplier instance;

    private final MocapDeviceManager manager;
    private final MocapActorConfig config;
    private volatile Form explicitTarget;
    private volatile MocapPose pendingPose;

    public static synchronized MocapPoseApplier getInstance() {
        if (instance == null) {
            instance = new MocapPoseApplier(
                MocapDeviceManager.getInstance(),
                MocapActorConfig.getInstance()
            );
        }
        return instance;
    }

    public MocapPoseApplier(MocapDeviceManager manager, MocapActorConfig config) {
        this.manager = manager;
        this.config = config;
        this.manager.addListener(this);
    }

    public void setExplicitTarget(Form target) {
        this.explicitTarget = isPosableForm(target) ? target : null;
    }

    @Override
    public void onDataReceived(MocapDevice device, MocapPose pose) {
        if (!BBSMocapAddon.isEnabled() || device != this.manager.getActiveDevice() || !device.canTransmitMotion()) {
            return;
        }
        this.pendingPose = pose;
    }

    /**
     * Called on the Minecraft client thread to safely apply the newest captured pose
     * to the active BBS model without cross-thread mutation.
     */
    public void flushToActiveModel() {
        MocapPose pose = this.pendingPose;
        if (pose == null) {
            return;
        }
        this.pendingPose = null;

        MocapDevice active = this.manager.getActiveDevice();
        if (!BBSMocapAddon.isEnabled() || active == null || !active.canTransmitMotion()) {
            return;
        }

        Form target = this.resolveTargetForm();
        if (target == null) {
            return;
        }

        Pose targetPose = getFormPose(target);
        if (targetPose == null) {
            return;
        }

        SkeletonRetargeter.applyToForm(pose, this.config, target, targetPose);
    }

    public static boolean isPosableForm(Form form) {
        return form instanceof ModelForm || form instanceof MobForm;
    }

    public static Pose getFormPose(Form form) {
        if (form instanceof ModelForm mf) {
            return mf.pose.get();
        }
        if (form instanceof MobForm mob) {
            return mob.pose.get();
        }
        return null;
    }

    public ModelForm resolveTargetModel() {
        Form f = this.resolveTargetForm();
        return f instanceof ModelForm mf ? mf : null;
    }

    public Form resolveTargetForm() {
        if (isPosableForm(this.explicitTarget)) {
            return this.explicitTarget;
        }

        // Runs every tick, even while leaving the world: getDashboard() would build one, which crashes without a world
        UIDashboard dashboard = BBSModClient.getDashboardIfCreated();
        if (dashboard != null) {
            // Check open Form Palette / Form Editor overlay first
            Form editorForm = findPosableFormInChildren(dashboard.overlay);
            if (editorForm == null) {
                editorForm = findPosableFormInChildren(dashboard.main);
            }
            if (editorForm != null) {
                return editorForm;
            }

            // Check selected Replay in Movie Editor
            UIFilmPanel filmPanel = dashboard.getPanel(UIFilmPanel.class);
            if (filmPanel != null && filmPanel.replayEditor != null) {
                Replay replay = filmPanel.replayEditor.getReplay();
                if (replay != null && isPosableForm(replay.form.get())) {
                    return replay.form.get();
                }
            }
        }

        // Fallback: live player morph in third-person / world view
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.player != null) {
            Morph morph = Morph.getMorph(mc.player);
            if (morph != null && isPosableForm(morph.getForm())) {
                return morph.getForm();
            }
        }

        return null;
    }

    private static Form findPosableFormInChildren(IUIElement root) {
        if (root == null) {
            return null;
        }
        if (root instanceof UIFormPalette palette && palette.editor != null) {
            Form form = palette.editor.form;
            if (isPosableForm(form)) {
                return form;
            }
        }
        if (root instanceof UIOverlay overlay) {
            for (IUIElement child : overlay.getChildren()) {
                Form found = findPosableFormInChildren(child);
                if (found != null) {
                    return found;
                }
            }
        }
        if (root instanceof mchorse.bbs_mod.ui.framework.elements.UIElement elem) {
            for (IUIElement child : elem.getChildren()) {
                if (child instanceof UIOverlay || child instanceof UIFormPalette) {
                    Form found = findPosableFormInChildren(child);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }
}
