package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.MocapPose;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MocapClipIoTest {
    @TempDir Path dir;

    private static MocapClip clip() {
        MocapClip clip = new MocapClip();
        for (int i = 0; i < 3; i++) {
            MocapPose pose = MocapPose.createCanonicalSkeleton();
            pose.setTimeMs(i * 33L);
            clip.addFrame(pose);
        }
        return clip;
    }

    @Test
    void damagedFilesAreRefusedWithoutException() throws Exception {
        Path good = dir.resolve("good.mocap.json");
        assertTrue(clip().save(good));
        String text = Files.readString(good);
        Path bad = dir.resolve("bad.mocap.json");
        for (int cut = 0; cut < text.length(); cut += Math.max(1, text.length() / 400)) {
            Files.writeString(bad, text.substring(0, cut));
            int at = cut;
            assertDoesNotThrow(() -> new MocapClip().load(bad), () -> "cut at " + at);
        }
        for (String junk : new String[] {"{", "}", "[", "{\"Version\":2,\"Frames\":[1,2]}", "{Version:x}", "\"", "nul", "{\"Version\":2,\"Frames\":[{\"Bones\":[{\"Name\":3}]}]}"}) {
            Files.writeString(bad, junk);
            assertDoesNotThrow(() -> new MocapClip().load(bad), junk);
        }
        Files.write(bad, new byte[] {(byte) 0xFF, (byte) 0xFE, 0, 1});
        assertFalse(assertDoesNotThrow(() -> new MocapClip().load(bad)));
    }

    @Test
    void roundTrip() {
        Path file = dir.resolve("a").resolve("clip.mocap.json");
        assertTrue(clip().save(file));
        MocapClip loaded = new MocapClip();
        assertTrue(loaded.load(file));
        assertEquals(3, loaded.getFrameCount());
        assertEquals(66L, loaded.getDurationMs());
    }
}
