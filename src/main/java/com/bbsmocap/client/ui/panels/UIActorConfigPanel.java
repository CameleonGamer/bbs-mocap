package com.bbsmocap.client.ui.panels;

import com.bbsmocap.client.MocapPoseApplier;
import com.bbsmocap.client.retarget.SkeletonAutoMapper;
import com.bbsmocap.client.retarget.SkeletonRetargeter;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import com.bbsmocap.common.data.MocapJointId;
import mchorse.bbs_mod.forms.FormUtils;
import mchorse.bbs_mod.forms.FormUtilsClient;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.forms.UIFormPalette;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.list.UILabelList;
import mchorse.bbs_mod.ui.framework.elements.input.list.UIStringList;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.framework.elements.utils.FontRenderer;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.Label;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import mchorse.bbs_mod.utils.Direction;

import java.util.List;
import java.util.function.Consumer;

/**
 * Desktop DCC Outliner / 3D Viewport / Property Inspector panel for Actor Configuration.
 */
public class UIActorConfigPanel extends UIDashboardPanel {

    private final MocapActorConfig config;

    private final UILabel titleLabel;
    private final UILabel formTargetLabel;
    private final MocapUiTheme.StatusLabel statusLabel;

    private final MocapUiTheme.DesktopButton pickModelBtn;
    private final MocapUiTheme.DesktopButton autoPresetBtn;
    private final UIButton clearModelBtn;

    // Column 1: Joint Mapping List
    private final MocapUiTheme.UICard listCard;
    private final UILabelList<MocapJointConfig> jointList;

    // Column 2: 3D Preview & Model Bone List
    private final MocapUiTheme.UICard previewCard;
    private final UIModelPreviewViewport modelViewport;
    private final UILabel modelBonesHeader;
    private final UIStringList modelBonesList;

    // Column 3: Joint Inspector
    private final UIScrollView rightScroll;
    private final UILabel jointLabel;
    private final UITextbox targetBone;

    private final UIToggle rotationToggle;
    private final UIToggle rotationX;
    private final UIToggle rotationY;
    private final UIToggle rotationZ;
    private final UIToggle invertRotX;
    private final UIToggle invertRotY;
    private final UIToggle invertRotZ;

    private final UIToggle translationToggle;
    private final UIToggle translationX;
    private final UIToggle translationY;
    private final UIToggle translationZ;
    private final UIToggle invertTransX;
    private final UIToggle invertTransY;
    private final UIToggle invertTransZ;

    private final UITrackpad rotScaleTrackpad;
    private final UITrackpad transScaleTrackpad;

    private MocapJointConfig selected;
    private Form pinnedForm;
    private Form defaultPreviewForm;
    private Form lastInspectedForm;
    private int lastBoneCount = -1;

    public UIActorConfigPanel(UIDashboard dashboard) {
        super(dashboard);
        this.config = MocapActorConfig.getInstance();

        // Title bar: title + target model on line 1, guidance / last result on line 2
        this.titleLabel = MocapUiTheme.label(L10n.lang("bbsmocap.actor.title"), MocapUiTheme.TEXT_PRIMARY);
        this.titleLabel.relative(this).xy(42, 7).w(150).h(12);

        this.formTargetLabel = MocapUiTheme.label(L10n.lang("bbsmocap.actor.no_target"), MocapUiTheme.TEXT_SECONDARY);
        this.formTargetLabel.labelAnchor(1.0F, 0.5F).relative(this).xy(196, 7).w(1.0F, -204).h(12);

        this.statusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.actor.guide"), MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel.relative(this).xy(42, 20).w(1.0F, -54).h(12);

        this.pickModelBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.actor.pick_model"), (b) -> this.openModelPicker());
        this.pickModelBtn.relative(this).xy(12, 40).wh(96, 20);
        this.pickModelBtn.tooltip(L10n.lang("bbsmocap.actor.pick_model_tip"), Direction.BOTTOM);

        this.autoPresetBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.preset_auto"), (b) -> this.applyAutoDetect());
        this.autoPresetBtn.relative(this).xy(112, 40).wh(96, 20);
        this.autoPresetBtn.tooltip(L10n.lang("bbsmocap.actor.preset_auto_tip"), Direction.BOTTOM);

        UIButton emoticonsPresetBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.preset_emoticons"), (b) -> this.applyPreset(MocapActorConfig.PRESET_EMOTICONS));
        emoticonsPresetBtn.relative(this).xy(220, 40).wh(96, 20);
        emoticonsPresetBtn.tooltip(L10n.lang("bbsmocap.actor.preset_emoticons_tip"), Direction.BOTTOM);

        UIButton standardPresetBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.preset_standard"), (b) -> this.applyPreset(MocapActorConfig.PRESET_STANDARD));
        standardPresetBtn.relative(this).xy(320, 40).wh(96, 20);
        standardPresetBtn.tooltip(L10n.lang("bbsmocap.actor.preset_standard_tip"), Direction.BOTTOM);

        // Last in the row, so nothing moves or leaves a hole when it is hidden
        this.clearModelBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.back_replay"), (b) -> {
            this.pinnedForm = null;
            MocapPoseApplier.getInstance().setExplicitTarget(null);
            this.lastInspectedForm = null;
            this.statusLabel.set(L10n.lang("bbsmocap.actor.sync_replay"), MocapUiTheme.ACCENT_TEAL);
        });
        this.clearModelBtn.relative(this).x(1.0F, -122).y(40).wh(112, 20);
        this.clearModelBtn.tooltip(L10n.lang("bbsmocap.actor.clear_model_tip"), Direction.BOTTOM);
        this.clearModelBtn.setVisible(false);

        // Column 1: Mapped Joint Outliner
        this.listCard = MocapUiTheme.cardPanel(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.joints"));
        this.listCard.relative(this).xy(10, 74).w(0.36F, -14).h(1.0F, -84);

        UILabel jointLegend = MocapUiTheme.label(L10n.lang("bbsmocap.actor.legend"), MocapUiTheme.TEXT_MUTED);
        jointLegend.relative(this.listCard).xy(8, 24).w(1.0F, -16).h(12);

        this.jointList = new UIJointList(this::pickJoint);
        this.jointList.relative(this.listCard).xy(8, 38).w(1.0F, -16).h(1.0F, -46);
        this.listCard.add(jointLegend, this.jointList);

        // Column 2: 3D Preview + Real Model Bones List
        this.previewCard = MocapUiTheme.cardPanel(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.preview"));
        this.previewCard.relative(this).x(0.36F, 4).y(74).w(0.27F, -8).h(1.0F, -84);

        this.modelViewport = new UIModelPreviewViewport();
        this.modelViewport.relative(this.previewCard).xy(8, 28).w(1.0F, -16).h(0.5F, -36);

        this.modelBonesHeader = MocapUiTheme.label(L10n.lang("bbsmocap.actor.model_bones").format(0), MocapUiTheme.TEXT_SECONDARY);
        this.modelBonesHeader.relative(this.previewCard).x(8).y(0.5F, -3).w(1.0F, -16).h(14);
        this.modelBonesHeader.tooltip(L10n.lang("bbsmocap.actor.bones_click_hint"), Direction.TOP);

        this.modelBonesList = MocapUiTheme.stringList((sel) -> {
            if (sel != null && !sel.isEmpty() && this.selected != null) {
                this.assignBoneToSelected(sel.get(0));
            }
        });
        this.modelBonesList.relative(this.previewCard).x(8).y(0.5F, 14).w(1.0F, -16).h(0.5F, -22);

        this.previewCard.add(this.modelViewport, this.modelBonesHeader, this.modelBonesList);

        // Column 3: Property Inspector
        this.rightScroll = MocapUiTheme.cardColumn();
        this.rightScroll.relative(this).x(0.63F, 4).y(74).w(0.37F, -8).h(1.0F, -84);

        // Card A: Bone Binding
        MocapUiTheme.UICard linkCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.actor.binding_header"));
        this.jointLabel = MocapUiTheme.label(L10n.lang("bbsmocap.actor.nojoint"), MocapUiTheme.TEXT_PRIMARY);

        this.targetBone = MocapUiTheme.textbox((text) -> {
            if (this.selected != null) {
                this.selected.targetBone = text.trim();
                this.config.save();
            }
        });
        this.targetBone.h(20);

        UIButton pickBoneBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.pick_bone"), (b) -> this.openBonePickerMenu());
        pickBoneBtn.wh(72, 20);

        UIIcon clearBoneBtn = MocapUiTheme.iconButton(Icons.CLOSE, (b) -> this.assignBoneToSelected(""));
        clearBoneBtn.wh(20, 20);
        clearBoneBtn.tooltip(L10n.lang("bbsmocap.actor.clear_bone_tip"), Direction.TOP);

        UIElement boneRow = UI.row(4, this.targetBone, pickBoneBtn, clearBoneBtn);
        boneRow.h(20);

        UIElement targetHint = MocapUiTheme.hint(L10n.lang("bbsmocap.actor.target_hint"));

        linkCard.add(this.jointLabel, boneRow, targetHint);

        // Card B: Rotation Axes
        MocapUiTheme.UICard rotCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.rotation"));
        this.rotationToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.actor.rotation"), false, (t) -> {
            if (this.selected != null) {
                this.selected.rotationEnabled = t.getValue();
                this.config.save();
            }
        });
        this.rotationToggle.h(20);

        UIElement rotHint = MocapUiTheme.hint(L10n.lang("bbsmocap.actor.rot_hint"));

        this.rotationX = this.axisToggle("bbsmocap.actor.axisx", (t, j) -> j.rotationX = t.getValue());
        this.invertRotX = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertRotX = t.getValue());
        UIElement rxRow = UI.row(14, this.rotationX, this.invertRotX);
        rxRow.h(20);

        this.rotationY = this.axisToggle("bbsmocap.actor.axisy", (t, j) -> j.rotationY = t.getValue());
        this.invertRotY = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertRotY = t.getValue());
        UIElement ryRow = UI.row(14, this.rotationY, this.invertRotY);
        ryRow.h(20);

        this.rotationZ = this.axisToggle("bbsmocap.actor.axisz", (t, j) -> j.rotationZ = t.getValue());
        this.invertRotZ = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertRotZ = t.getValue());
        UIElement rzRow = UI.row(14, this.rotationZ, this.invertRotZ);
        rzRow.h(20);

        rotCard.add(this.rotationToggle, rotHint, rxRow, ryRow, rzRow);

        // Card C: Translation & Axes
        MocapUiTheme.UICard transCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.position"));
        this.translationToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.actor.translation"), false, (t) -> {
            if (this.selected != null) {
                this.selected.translationEnabled = t.getValue();
                this.config.save();
            }
        });
        this.translationToggle.h(20);

        UIElement transHint = MocapUiTheme.hint(L10n.lang("bbsmocap.actor.trans_hint"));

        this.translationX = this.axisToggle("bbsmocap.actor.axisx", (t, j) -> j.translationX = t.getValue());
        this.invertTransX = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertTransX = t.getValue());
        UIElement txRow = UI.row(14, this.translationX, this.invertTransX);
        txRow.h(20);

        this.translationY = this.axisToggle("bbsmocap.actor.axisy", (t, j) -> j.translationY = t.getValue());
        this.invertTransY = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertTransY = t.getValue());
        UIElement tyRow = UI.row(14, this.translationY, this.invertTransY);
        tyRow.h(20);

        this.translationZ = this.axisToggle("bbsmocap.actor.axisz", (t, j) -> j.translationZ = t.getValue());
        this.invertTransZ = this.axisToggle("bbsmocap.actor.invert", (t, j) -> j.invertTransZ = t.getValue());
        UIElement tzRow = UI.row(14, this.translationZ, this.invertTransZ);
        tzRow.h(20);

        transCard.add(this.translationToggle, transHint, txRow, tyRow, tzRow);

        // Card D: Multipliers & Ground Lock
        MocapUiTheme.UICard scaleCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.actor.scaling_header"));
        this.rotScaleTrackpad = MocapUiTheme.trackpad((v) -> {
            if (this.selected != null) {
                this.selected.rotationScale = (float) v.doubleValue();
                this.config.save();
            }
        });
        this.rotScaleTrackpad.limit(0.0, 2.5).values(0.5, 1.0, 1.5).setValue(1.0);
        this.rotScaleTrackpad.forcedLabel(L10n.lang("bbsmocap.actor.rot_scale"));
        this.rotScaleTrackpad.h(20);

        this.transScaleTrackpad = MocapUiTheme.trackpad((v) -> {
            if (this.selected != null) {
                this.selected.translationScale = (float) v.doubleValue();
                this.config.save();
            }
        });
        this.transScaleTrackpad.limit(0.0, 3.0).values(0.5, 1.0, 1.5).setValue(1.0);
        this.transScaleTrackpad.forcedLabel(L10n.lang("bbsmocap.actor.trans_scale"));
        this.transScaleTrackpad.h(20);

        UIButton applyAllScaleBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.apply_scale_all"), (b) -> this.applyScaleToAllJoints());
        applyAllScaleBtn.h(20);

        UIButton resetJointBtn = MocapUiTheme.button(L10n.lang("bbsmocap.actor.reset_joint"), (b) -> this.resetSelectedJointAxes());
        resetJointBtn.h(20);

        UIElement scaleBtnRow = UI.row(4, applyAllScaleBtn, resetJointBtn);
        scaleBtnRow.h(20);

        scaleCard.add(this.rotScaleTrackpad, this.transScaleTrackpad, scaleBtnRow);

        this.rightScroll.add(linkCard, rotCard, transCard, scaleCard);

        this.add(
            this.titleLabel, this.formTargetLabel, this.statusLabel,
            this.pickModelBtn, this.autoPresetBtn, emoticonsPresetBtn, standardPresetBtn, this.clearModelBtn,
            this.listCard, this.previewCard, this.rightScroll
        );

        this.populateJointList();
    }

    @Override
    public void disappear() {
        super.disappear();
        MocapPoseApplier.getInstance().setExplicitTarget(null);
    }

    private UIToggle axisToggle(String key, AxisCallback cb) {
        UIToggle toggle = MocapUiTheme.toggle(L10n.lang(key), false, (t) -> {
            if (this.selected != null) {
                cb.apply(t, this.selected);
                this.config.save();
            }
        });
        toggle.h(20);
        return toggle;
    }

    private void openModelPicker() {
        Form initial = this.getEffectiveTargetForm();
        UIFormPalette.open(this.dashboard.main, false, initial, (picked) -> {
            if (picked != null && MocapPoseApplier.isPosableForm(picked)) {
                this.pinnedForm = FormUtils.copy(picked);
                MocapPoseApplier.getInstance().setExplicitTarget(this.pinnedForm);
                this.lastInspectedForm = null;
                this.clearModelBtn.setVisible(true);
                this.statusLabel.set(L10n.lang("bbsmocap.actor.model_pinned").format(this.pinnedForm.getDisplayName()), MocapUiTheme.ACCENT_AMBER);
            }
        });
    }

    private Form getEffectiveTargetForm() {
        if (this.pinnedForm != null) {
            return this.pinnedForm;
        }
        return MocapPoseApplier.getInstance().resolveTargetForm();
    }

    private Form getPreviewRenderForm() {
        Form effective = this.getEffectiveTargetForm();
        if (effective != null) {
            return effective;
        }
        if (this.defaultPreviewForm == null) {
            ModelForm mf = new ModelForm();
            mf.model.set("emoticons/steve");
            this.defaultPreviewForm = mf;
        }
        return this.defaultPreviewForm;
    }

    private void assignBoneToSelected(String boneName) {
        if (this.selected == null) {
            return;
        }
        String clean = boneName != null ? boneName.trim() : "";
        this.selected.targetBone = clean;
        if (!clean.isEmpty() && !this.selected.rotationEnabled && !this.selected.translationEnabled) {
            this.selected.rotationEnabled = true;
            this.rotationToggle.setValue(true);
        }
        if (clean.isEmpty()) {
            this.selected.rotationEnabled = false;
            this.selected.translationEnabled = false;
            this.rotationToggle.setValue(false);
            this.translationToggle.setValue(false);
        }
        this.targetBone.setText(clean);
        this.config.save();
    }

    private void openBonePickerMenu() {
        Form form = this.getPreviewRenderForm();
        List<String> bones = FormUtilsClient.getBones(form);
        this.getContext().replaceContextMenu((menu) -> {
            menu.action(Icons.CLOSE, L10n.lang("bbsmocap.actor.bone_none"), () -> this.assignBoneToSelected(""));
            if (bones != null) {
                for (String bone : bones) {
                    menu.action(Icons.LIMB, IKey.raw(bone), () -> this.assignBoneToSelected(bone));
                }
            }
        });
    }

    private void resetSelectedJointAxes() {
        if (this.selected == null) {
            return;
        }
        this.selected.rotationX = true;
        this.selected.rotationY = true;
        this.selected.rotationZ = true;
        this.selected.translationX = true;
        this.selected.translationY = true;
        this.selected.translationZ = true;
        this.selected.invertRotX = false;
        this.selected.invertRotY = false;
        this.selected.invertRotZ = false;
        this.selected.invertTransX = false;
        this.selected.invertTransY = false;
        this.selected.invertTransZ = false;
        this.selected.rotationScale = 1.0f;
        this.selected.translationScale = 1.0f;
        this.config.save();
        this.loadJointIntoForm(this.selected);
        this.statusLabel.set(L10n.lang("bbsmocap.actor.joint_reset_done"), MocapUiTheme.ACCENT_AMBER);
    }

    private void applyScaleToAllJoints() {
        float rs = (float) this.rotScaleTrackpad.getValue();
        float ts = (float) this.transScaleTrackpad.getValue();
        for (MocapJointConfig jc : this.config.getJointList()) {
            jc.rotationScale = rs;
            jc.translationScale = ts;
        }
        this.config.save();
        this.statusLabel.set(L10n.lang("bbsmocap.actor.scale_all_done"), MocapUiTheme.ACCENT_TEAL);
    }

    private void applyAutoDetect() {
        this.config.applyPreset(MocapActorConfig.PRESET_AUTO);
        Form target = this.getEffectiveTargetForm();
        int detectedCount = 0;
        if (target != null) {
            SkeletonAutoMapper.ResolvedRig rig = SkeletonRetargeter.resolveRigForForm(this.config, target);
            for (MocapJointConfig resolved : rig.byTargetBone.values()) {
                if (SkeletonAutoMapper.SPECIAL_VILLAGER_ARMS.equals(resolved.jointName)) {
                    MocapJointConfig lArm = this.config.getJoint(MocapJointId.LEFT_ARM);
                    MocapJointConfig rArm = this.config.getJoint(MocapJointId.RIGHT_ARM);
                    if (lArm != null) {
                        lArm.targetBone = resolved.targetBone;
                        lArm.rotationEnabled = true;
                    }
                    if (rArm != null) {
                        rArm.targetBone = resolved.targetBone;
                        rArm.rotationEnabled = true;
                    }
                    continue;
                }
                MocapJointConfig jc = this.config.getJoint(resolved.jointName);
                if (jc != null) {
                    jc.targetBone = resolved.targetBone;
                    jc.rotationEnabled = resolved.rotationEnabled;
                    jc.translationEnabled = resolved.translationEnabled;
                }
            }
            detectedCount = rig.byTargetBone.size();
        }
        this.config.save();
        this.populateJointList();
        if (detectedCount > 0 && target != null) {
            this.statusLabel.set(L10n.lang("bbsmocap.actor.auto_detected").format(detectedCount, target.getDisplayName()), MocapUiTheme.ACCENT_TEAL);
        } else {
            this.statusLabel.set(L10n.lang("bbsmocap.actor.need_model_hint"), MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void applyPreset(String preset) {
        this.config.applyPreset(preset);
        this.config.save();
        this.populateJointList();
        this.statusLabel.set(L10n.lang("bbsmocap.actor.preset_applied"), MocapUiTheme.ACCENT_AMBER);
    }

    private void populateJointList() {
        int prevIdx = Math.max(0, this.jointList.getIndex());
        this.jointList.clear();
        List<MocapJointConfig> list = this.config.getJointList();
        for (MocapJointConfig joint : list) {
            this.jointList.add(L10n.lang("bbsmocap.joint." + joint.jointName), joint);
        }
        if (!list.isEmpty()) {
            int idx = Math.min(prevIdx, list.size() - 1);
            this.jointList.setIndex(idx);
            this.loadJointIntoForm(list.get(idx));
        }
    }

    private void pickJoint(List<Label<MocapJointConfig>> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        this.loadJointIntoForm(list.get(0).value);
    }

    private void loadJointIntoForm(MocapJointConfig joint) {
        this.selected = joint;
        this.jointLabel.label = L10n.lang("bbsmocap.joint." + joint.jointName);
        this.rotationToggle.setValue(joint.rotationEnabled);
        this.rotationX.setValue(joint.rotationX);
        this.rotationY.setValue(joint.rotationY);
        this.rotationZ.setValue(joint.rotationZ);
        this.invertRotX.setValue(joint.invertRotX);
        this.invertRotY.setValue(joint.invertRotY);
        this.invertRotZ.setValue(joint.invertRotZ);
        this.translationToggle.setValue(joint.translationEnabled);
        this.translationX.setValue(joint.translationX);
        this.translationY.setValue(joint.translationY);
        this.translationZ.setValue(joint.translationZ);
        this.invertTransX.setValue(joint.invertTransX);
        this.invertTransY.setValue(joint.invertTransY);
        this.invertTransZ.setValue(joint.invertTransZ);
        this.targetBone.setText(joint.targetBone);
        this.rotScaleTrackpad.setValue(joint.rotationScale);
        this.transScaleTrackpad.setValue(joint.translationScale);
    }

    @Override
    public void update() {
        super.update();
        if (this.pinnedForm != null) {
            MocapPoseApplier.getInstance().setExplicitTarget(this.pinnedForm);
        }
        this.clearModelBtn.setVisible(this.pinnedForm != null);

        Form target = this.getEffectiveTargetForm();
        if (target != null) {
            this.formTargetLabel.label = L10n.lang("bbsmocap.actor.target_form").format(target.getDisplayName());
            this.formTargetLabel.color(MocapUiTheme.ACCENT_TEAL);
        } else {
            this.formTargetLabel.label = L10n.lang("bbsmocap.actor.no_target");
            this.formTargetLabel.color(MocapUiTheme.TEXT_SECONDARY);
        }
        this.pickModelBtn.setPrimary(target == null);
        this.autoPresetBtn.setPrimary(target != null);

        Form renderForm = this.getPreviewRenderForm();
        this.modelViewport.setForm(renderForm, target != null);

        List<String> bones = FormUtilsClient.getBones(renderForm);
        int count = bones != null ? bones.size() : 0;
        if (renderForm != this.lastInspectedForm || count != this.lastBoneCount) {
            this.lastInspectedForm = renderForm;
            this.lastBoneCount = count;
            this.modelBonesHeader.label = L10n.lang("bbsmocap.actor.model_bones").format(count);
            this.modelBonesList.clear();
            if (bones != null) {
                for (String b : bones) {
                    this.modelBonesList.add(b);
                }
            }
        }
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.area);
        MocapUiTheme.drawWindowHeader(context.batcher, this.area, 68);
        super.render(context);
    }

    private static class UIModelPreviewViewport extends UIElement {
        private Form form;
        private boolean activeTarget;

        void setForm(Form form, boolean activeTarget) {
            this.form = form;
            this.activeTarget = activeTarget;
        }

        @Override
        public void render(UIContext context) {
            super.render(context);
            Area a = this.area;
            if (a.w <= 10 || a.h <= 10) {
                return;
            }
            Batcher2D b = context.batcher;
            MocapUiTheme.drawRoundedBox(b, a.x, a.y, a.w, a.h, 4.0f, MocapUiTheme.INPUT_BG);

            if (this.form != null) {
                b.clip(a, context);
                try {
                    FormUtilsClient.renderUI(this.form, context, a.x, a.y, a.ex(), a.ey());
                } catch (Throwable ignored) {
                } finally {
                    b.unclip(context);
                }
            }

            MocapUiTheme.drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, MocapUiTheme.CARD_BORDER);

            String badge = this.activeTarget
                ? L10n.lang("bbsmocap.actor.preview_live").get()
                : L10n.lang("bbsmocap.actor.preview_sample").get();
            MocapUiTheme.drawDotPill(b, a.x + 6, a.y + 6, badge, this.activeTarget ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.TEXT_MUTED);
        }
    }

    /**
     * Joint on the left, target bone and transmitted channels on the right.
     * Reads the configuration while drawing, so every edit shows up at once.
     */
    private static class UIJointList extends MocapUiTheme.DesktopLabelList<MocapJointConfig> {

        UIJointList(Consumer<List<Label<MocapJointConfig>>> callback) {
            super(callback);
        }

        @Override
        protected void renderElementPart(
            UIContext context, Label<MocapJointConfig> element, int i, int x, int y, boolean hover, boolean selected
        ) {
            MocapJointConfig joint = element.value;
            boolean linked = joint.targetBone != null && !joint.targetBone.isEmpty()
                && (joint.rotationEnabled || joint.translationEnabled);
            Batcher2D b = context.batcher;
            FontRenderer font = b.getFont();
            int ty = y + (this.scroll.scrollItemSize - font.getHeight()) / 2;
            int right = x + this.area.w - 10;

            String mode = !linked ? "-" : (joint.rotationEnabled ? "R" : "") + (joint.translationEnabled ? "T" : "");
            b.text(mode, right - font.getWidth(mode), ty, linked ? MocapUiTheme.ACCENT_AMBER : MocapUiTheme.TEXT_DISABLED, false);
            right -= 18;

            String name = element.title.get();
            int nameColor = !linked ? MocapUiTheme.TEXT_MUTED : (selected || hover ? MocapUiTheme.TEXT_PRIMARY : MocapUiTheme.TEXT_SECONDARY);
            String fittedName = font.limitToWidth(name, Math.max(8, right - x - 10));
            b.text(fittedName, x + 10, ty, nameColor, false);

            int room = right - (x + 10 + font.getWidth(fittedName) + 8);
            if (linked && room > 16) {
                String bone = font.limitToWidth(joint.targetBone, room);
                b.text(bone, right - font.getWidth(bone), ty, MocapUiTheme.TEXT_MUTED, false);
            }
        }
    }

    private interface AxisCallback {
        void apply(UIToggle toggle, MocapJointConfig joint);
    }
}
