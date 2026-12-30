package com.bbsmocap.client.devices;

import mchorse.bbs_mod.data.DataParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class DeviceErrorStringsTest {

    /** Chaque nom de message utilisé dans le code doit exister dans les deux langues, et inversement. */
    @Test
    void everyErrorIsTranslated() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        while (!Files.exists(root.resolve("build.gradle"))) root = root.getParent();
        Set<String> used = new TreeSet<>();
        Pattern calls = Pattern.compile("(?:failWith|rejectConnectionWith)\\(\"(\\w+)\"|\"(kinect_[a-z]+)\"");
        try (var files = Files.list(root.resolve("src/main/java/com/bbsmocap/client/devices"))) {
            for (Path file : files.toList()) {
                var m = calls.matcher(Files.readString(file));
                while (m.find()) used.add("bbsmocap.device_error." + (m.group(1) != null ? m.group(1) : m.group(2)));
            }
        }
        used.remove("bbsmocap.device_error.kinect_"); // identifiant du périphérique
        for (String lang : new String[] {"en_us", "fr_fr"}) {
            try (var in = getClass().getResourceAsStream("/assets/bbsmocap/strings/devices/" + lang + ".json")) {
                var map = DataParser.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)).asMap();
                assertEquals(used, new TreeSet<>(map.keys()), lang);
            }
        }
    }
}
