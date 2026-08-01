package com.bbsmocap.client.ui.panels;

import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.list.UILabelList;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.Label;

import java.util.List;

/**
 * Actor Configuration menu.
 *
 * Defines how the detected movements are transmitted to the animated
 * model. For every skeleton joint it is possible to choose whether the
 * rotation and/or translation is transmitted, and which rotation and
 * translation axes are used.
 */
public class UIActorConfigPanel extends UIDashboardPanel {

    private final MocapActorConfig config;

    private final UILabel titleLabel;
    private final UILabelList<MocapJointConfig> jointList;
    private final UILabel jointLabel;
    private final UIToggle rotationToggle;
    private final UIToggle rotationX;
    private final UIToggle rotationY;
    private final UIToggle rotationZ;
    private final UIToggle translationToggle;
    private final UIToggle translationX;
    private final UIToggle translationY;
    private final UIToggle translationZ;
    private final UILabel targetLabel;
    private final UITextbox targetBone;

    private MocapJointConfig selected;

    public UIActorConfigPanel(UIDashboard dashboard) {
        super(dashboard);

        this.config = new MocapActorConfig();

        this.titleLabel = new UILabel(L10n.lang("bbsmocap.actor.title"));
        this.titleLabel.relative(this).xy(10, 8);
        this.titleLabel.color(0xFF55AAFF);

        this.jointList = new UILabelList<>((list) -> this.pickJoint(list));
        this.jointList.relative(this).xy(10, 30).wh(180, 200);
        this.jointList.background();

        this.jointLabel = new UILabel(L10n.lang("bbsmocap.actor.nojoint"));
        this.jointLabel.relative(this).xy(200, 30);

        this.rotationToggle = new UIToggle(L10n.lang("bbsmocap.actor.rotation"), (toggle) -> {
            if (this.selected != null) {
                this.selected.rotationEnabled = toggle.getValue();
            }
        });
        this.rotationToggle.relative(this).xy(200, 54).wh(160, 20);

        this.rotationX = this.createAxisToggle("bbsmocap.actor.axisx", 78, (toggle, joint) -> joint.rotationX = toggle.getValue());
        this.rotationY = this.createAxisToggle("bbsmocap.actor.axisy", 102, (toggle, joint) -> joint.rotationY = toggle.getValue());
        this.rotationZ = this.createAxisToggle("bbsmocap.actor.axisz", 126, (toggle, joint) -> joint.rotationZ = toggle.getValue());

        this.translationToggle = new UIToggle(L10n.lang("bbsmocap.actor.translation"), (toggle) -> {
            if (this.selected != null) {
                this.selected.translationEnabled = toggle.getValue();
            }
        });
        this.translationToggle.relative(this).xy(200, 154).wh(160, 20);

        this.translationX = this.createAxisToggle("bbsmocap.actor.axisx", 178, (toggle, joint) -> joint.translationX = toggle.getValue());
        this.translationY = this.createAxisToggle("bbsmocap.actor.axisy", 202, (toggle, joint) -> joint.translationY = toggle.getValue());
        this.translationZ = this.createAxisToggle("bbsmocap.actor.axisz", 226, (toggle, joint) -> joint.translationZ = toggle.getValue());

        this.targetLabel = new UILabel(L10n.lang("bbsmocap.actor.target"));
        this.targetLabel.relative(this).xy(200, 254);

        this.targetBone = new UITextbox((text) -> {
            if (this.selected != null && !text.isEmpty()) {
                this.selected.targetBone = text;
            }
        });
        this.targetBone.relative(this).xy(200, 274).wh(180, 20);
        this.targetBone.setText("");

        this.add(this.titleLabel);
        this.add(this.jointList);
        this.add(this.jointLabel);
        this.add(this.rotationToggle);
        this.add(this.rotationX);
        this.add(this.rotationY);
        this.add(this.rotationZ);
        this.add(this.translationToggle);
        this.add(this.translationX);
        this.add(this.translationY);
        this.add(this.translationZ);
        this.add(this.targetLabel);
        this.add(this.targetBone);

        this.populateJointList();
    }

    private UIToggle createAxisToggle(String key, int y, AxisCallback callback) {
        UIToggle toggle = new UIToggle(L10n.lang(key), (t) -> {
            if (this.selected != null) {
                callback.apply(t, this.selected);
            }
        });
        toggle.relative(this).xy(200, y).wh(160, 20);
        return toggle;
    }

    private void populateJointList() {
        for (MocapJointConfig joint : this.config.getJointList()) {
            this.jointList.add(L10n.lang("bbsmocap.joint." + joint.jointName), joint);
        }
    }

    private void pickJoint(List<Label<MocapJointConfig>> list) {
        if (list == null || list.isEmpty()) {
            return;
        }

        this.selected = list.get(0).value;

        this.jointLabel.label = L10n.lang("bbsmocap.actor.joint").format(L10n.lang("bbsmocap.joint." + this.selected.jointName));
        this.rotationToggle.setValue(this.selected.rotationEnabled);
        this.rotationX.setValue(this.selected.rotationX);
        this.rotationY.setValue(this.selected.rotationY);
        this.rotationZ.setValue(this.selected.rotationZ);
        this.translationToggle.setValue(this.selected.translationEnabled);
        this.translationX.setValue(this.selected.translationX);
        this.translationY.setValue(this.selected.translationY);
        this.translationZ.setValue(this.selected.translationZ);
        this.targetBone.setText(this.selected.targetBone);
    }

    private interface AxisCallback {
        void apply(UIToggle toggle, MocapJointConfig joint);
    }
}
