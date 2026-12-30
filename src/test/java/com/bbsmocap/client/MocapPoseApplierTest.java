package com.bbsmocap.client;

import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.devices.MocapDeviceManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MocapPoseApplierTest {

    /** Partie quittée : BBS a jeté son interface, et la reconstruire sans monde fait planter le jeu. */
    @Test
    void lookingForTheLiveTargetDoesNotBuildTheDashboard() {
        MocapPoseApplier applier = new MocapPoseApplier(MocapDeviceManager.getInstance(), new MocapActorConfig());
        assertNull(applier.resolveTargetForm());
    }
}
