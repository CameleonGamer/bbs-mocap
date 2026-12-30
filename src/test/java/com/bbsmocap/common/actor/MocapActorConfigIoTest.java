package com.bbsmocap.common.actor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MocapActorConfigIoTest {
    @TempDir Path dir;

    @Test
    void damagedConfigFallsBackToDefaults() throws Exception {
        Path file = dir.resolve("actor_config.json");
        MocapActorConfig config = new MocapActorConfig() {
            @Override public Path getConfigPath() { return file; }
        };
        config.applyPreset(MocapActorConfig.PRESET_STANDARD);
        assertTrue(config.save());
        String text = Files.readString(file);
        for (int cut = 0; cut < text.length(); cut += Math.max(1, text.length() / 400)) {
            Files.writeString(file, text.substring(0, cut));
            int at = cut;
            assertDoesNotThrow(config::load, () -> "cut at " + at);
        }
    }
}
