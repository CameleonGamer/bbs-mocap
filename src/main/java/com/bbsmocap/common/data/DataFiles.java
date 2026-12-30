package com.bbsmocap.common.data;

import mchorse.bbs_mod.data.DataParser;
import mchorse.bbs_mod.data.DataStringifier;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.MapType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Reads and writes BBS data files without ever exposing a half-written or damaged file.
 */
public final class DataFiles {

    private DataFiles() {}

    /**
     * @return the root map, or null when the file is missing, unreadable or damaged
     *         (DataParser throws unchecked exceptions on malformed input)
     */
    public static MapType readMap(Path file) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            BaseType data = DataParser.parse(Files.readString(file, StandardCharsets.UTF_8));
            return data != null && data.isMap() ? data.asMap() : null;
        } catch (IOException | RuntimeException e) {
            System.err.println("[bbsmocap] Cannot read " + file + ": " + e);
            return null;
        }
    }

    /**
     * Writes next to the target then moves it into place, so a crash or a full disk
     * never destroys the previous version of the file.
     */
    public static boolean writeMap(Path file, MapType data) {
        DataStringifier stringifier = new DataStringifier();
        stringifier.jsonLike();

        Path tmp = null;
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            tmp = dir.resolve(file.getFileName() + ".tmp");
            Files.write(tmp, stringifier.toString(data).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                }
            }
            return false;
        }
    }
}
