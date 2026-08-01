package com.bbsmocap.client;

import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.forms.FormUtilsClient;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import org.joml.Vector3f;

/**
 * Transmits captured motion to the model currently opened in BBS.
 *
 * The model acts as a mocap actor: the rotation/translation of each
 * captured joint is written to the matching bone of the model pose,
 * according to the Actor Configuration (enabled channels and axes).
 */
public class MocapPoseApplier implements MocapDeviceManager.DeviceListener {

    private final MocapDeviceManager manager;
    private final MocapActorConfig config;

    private final Vector3f euler = new Vector3f();

    public MocapPoseApplier(MocapDeviceManager manager, MocapActorConfig config) {
        this.manager = manager;
        this.config = config;
        this.manager.addListener(this);
    }

    @Override
    public void onDataReceived(MocapDevice device, MocapPose pose) {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active != device) {
            return;
        }

        Form form = FormUtilsClient.getCurrentForm();
        if (!(form instanceof ModelForm)) {
            return;
        }

        ModelForm model = (ModelForm) form;
        Pose modelPose = model.pose.get();

        for (MocapJointConfig joint : this.config.getJointList()) {
            MocapBone bone = pose.getBone(joint.jointName);
            if (bone == null) {
                continue;
            }

            PoseTransform transform = modelPose.get(joint.targetBone);
            if (transform == null) {
                transform = new PoseTransform();
                modelPose.transforms.put(joint.targetBone, transform);
            }

            if (joint.rotationEnabled) {
                this.euler.set(bone.getRotation().getEulerAnglesXYZ(new Vector3f()));
                transform.rotate.set(
                    joint.rotationX ? (float) Math.toDegrees(this.euler.x) : transform.rotate.x,
                    joint.rotationY ? (float) Math.toDegrees(this.euler.y) : transform.rotate.y,
                    joint.rotationZ ? (float) Math.toDegrees(this.euler.z) : transform.rotate.z
                );
            }

            if (joint.translationEnabled) {
                Vector3f position = bone.getPosition();
                transform.translate.set(
                    joint.translationX ? position.x : transform.translate.x,
                    joint.translationY ? position.y : transform.translate.y,
                    joint.translationZ ? position.z : transform.translate.z
                );
            }
        }
    }
}
