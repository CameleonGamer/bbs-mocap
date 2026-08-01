package com.bbsmocap.common.actor;

import com.bbsmocap.common.data.MocapJointId;
import mchorse.bbs_mod.data.DataParser;
import mchorse.bbs_mod.data.DataStringifier;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.MapType;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared, persisted Actor Configuration.
 *
 * Defaults to the "BBS Emoticons" bone mapping verified against BBS CML Edition's
 * bundled emoticons models (anchor, body, low_body, head, left_arm, low_left_arm,
 * right_arm, low_right_arm, left_leg, low_left_leg, right_leg, low_leg_right),
 * and also offers a 1:1 "Standard 19-Joint Rig" preset for custom models.
 */
public class MocapActorConfig {

    public static final String PRESET_EMOTICONS = "emoticons";
    public static final String PRESET_STANDARD = "standard";
    public static final String PRESET_AUTO = "auto";

    public static final List<String> JOINTS = MocapJointId.ALL;

    private static MocapActorConfig instance;

    private final Map<String, MocapJointConfig> joints = new LinkedHashMap<>();
    private String activePreset = PRESET_EMOTICONS;

    public static synchronized MocapActorConfig getInstance() {
        if (instance == null) {
            instance = new MocapActorConfig();
            instance.load();
        }
        return instance;
    }

    public MocapActorConfig() {
        this.applyPreset(PRESET_EMOTICONS);
    }

    public String getActivePreset() {
        return this.activePreset;
    }

    public Map<String, MocapJointConfig> getJoints() {
        return this.joints;
    }

    public MocapJointConfig getJoint(String name) {
        return this.joints.get(name);
    }

    public List<MocapJointConfig> getJointList() {
        return new ArrayList<>(this.joints.values());
    }

    public void applyPreset(String preset) {
        this.joints.clear();
        if (PRESET_STANDARD.equals(preset)) {
            this.activePreset = PRESET_STANDARD;
        } else if (PRESET_AUTO.equals(preset)) {
            this.activePreset = PRESET_AUTO;
        } else {
            this.activePreset = PRESET_EMOTICONS;
        }

        if (PRESET_STANDARD.equals(this.activePreset)) {
            for (String joint : JOINTS) {
                MocapJointConfig cfg = new MocapJointConfig(joint, joint);
                cfg.rotationEnabled = true;
                cfg.translationEnabled = MocapJointId.PELVIS.equals(joint);
                this.joints.put(joint, cfg);
            }
            return;
        }

        if (PRESET_AUTO.equals(this.activePreset)) {
            for (String joint : JOINTS) {
                MocapJointConfig cfg = new MocapJointConfig(joint, "");
                cfg.rotationEnabled = true;
                cfg.translationEnabled = MocapJointId.PELVIS.equals(joint);
                this.joints.put(joint, cfg);
            }
            return;
        }

        // Default preset mapped to BBS Emoticons rigged models (steve/alex .bobj)
        this.putEmoticonsJoint(MocapJointId.PELVIS, "body", true, true);
        this.putEmoticonsJoint(MocapJointId.ABDOMEN, "", false, false);
        this.putEmoticonsJoint(MocapJointId.TORSO, "low_body", true, false);
        this.putEmoticonsJoint(MocapJointId.NECK, "", false, false);
        this.putEmoticonsJoint(MocapJointId.HEAD, "head", true, false);

        this.putEmoticonsJoint(MocapJointId.LEFT_SHOULDER, "", false, false);
        this.putEmoticonsJoint(MocapJointId.LEFT_ARM, "left_arm", true, false);
        this.putEmoticonsJoint(MocapJointId.LEFT_FOREARM, "low_left_arm", true, false);
        this.putEmoticonsJoint(MocapJointId.LEFT_HAND, "", false, false);

        this.putEmoticonsJoint(MocapJointId.RIGHT_SHOULDER, "", false, false);
        this.putEmoticonsJoint(MocapJointId.RIGHT_ARM, "right_arm", true, false);
        this.putEmoticonsJoint(MocapJointId.RIGHT_FOREARM, "low_right_arm", true, false);
        this.putEmoticonsJoint(MocapJointId.RIGHT_HAND, "", false, false);

        this.putEmoticonsJoint(MocapJointId.LEFT_THIGH, "left_leg", true, false);
        this.putEmoticonsJoint(MocapJointId.LEFT_LEG, "low_left_leg", true, false);
        this.putEmoticonsJoint(MocapJointId.LEFT_FOOT, "", false, false);

        this.putEmoticonsJoint(MocapJointId.RIGHT_THIGH, "right_leg", true, false);
        this.putEmoticonsJoint(MocapJointId.RIGHT_LEG, "low_leg_right", true, false);
        this.putEmoticonsJoint(MocapJointId.RIGHT_FOOT, "", false, false);
    }

    private void putEmoticonsJoint(String jointName, String targetBone, boolean rotEnabled, boolean transEnabled) {
        MocapJointConfig cfg = new MocapJointConfig(jointName, targetBone);
        cfg.rotationEnabled = rotEnabled;
        cfg.translationEnabled = transEnabled;
        this.joints.put(jointName, cfg);
    }

    public Path getConfigPath() {
        try {
            return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("actor_config.json");
        } catch (Throwable ignored) {
            return Path.of("config", "bbsmocap", "actor_config.json");
        }
    }

    public synchronized boolean save() {
        MapType root = new MapType();
        root.putString("Preset", this.activePreset);

        MapType jointsMap = new MapType();
        for (Map.Entry<String, MocapJointConfig> entry : this.joints.entrySet()) {
            jointsMap.put(entry.getKey(), entry.getValue().toData());
        }
        root.put("Joints", jointsMap);

        DataStringifier stringifier = new DataStringifier();
        stringifier.jsonLike();
        try {
            Path path = this.getConfigPath();
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Files.write(path, stringifier.toString(root).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    public synchronized boolean load() {
        Path path = this.getConfigPath();
        if (!Files.exists(path)) {
            return false;
        }
        try {
            BaseType parsed = DataParser.parse(Files.readString(path, StandardCharsets.UTF_8));
            if (parsed == null || !parsed.isMap()) {
                return false;
            }
            MapType root = parsed.asMap();
            String preset = root.getString("Preset", PRESET_EMOTICONS);
            this.applyPreset(preset);

            MapType jointsMap = root.getMap("Joints");
            if (jointsMap != null) {
                for (String key : JOINTS) {
                    if (jointsMap.has(key)) {
                        MocapJointConfig cfg = this.joints.get(key);
                        if (cfg != null) {
                            cfg.fromData(jointsMap.getMap(key));
                        }
                    }
                }
            }
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }
}
