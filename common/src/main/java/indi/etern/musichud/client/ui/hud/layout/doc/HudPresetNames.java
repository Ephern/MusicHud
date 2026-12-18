package indi.etern.musichud.client.ui.hud.layout.doc;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Only ordinary local presets derive their file name from the display name. */
final class HudPresetNames {
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9\\p{IsHan}]+");
    private static final Pattern DEVICE = Pattern.compile("con|prn|aux|nul|com[0-9]|lpt[0-9]");

    private HudPresetNames() {}

    static String uniqueDisplayName(String requested, Collection<String> names) {
        var used = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.forEach(name -> used.add(name.strip()));
        String base = requested.strip();
        String candidate = base;
        for (int n = 2; used.contains(candidate); n++) candidate = base + " " + n;
        return candidate;
    }

    static Path available(Path dir, String name, Path current) {
        String stem = SEPARATORS.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("_");
        // Bound both UTF-8 component length and the temporary suffix used by ClientDataFileStore.
        if (stem.codePointCount(0, stem.length()) > 48) stem = stem.substring(0, stem.offsetByCodePoints(0, 48));
        stem = stem.replaceAll("^_|_$", "");
        if (stem.isEmpty()) stem = "preset";
        if (DEVICE.matcher(stem).matches()) stem = "preset_" + stem;
        for (int n = 1; ; n++) {
            String candidate = n == 1 ? stem : stem + "_" + n;
            if (HudPresetRepository.DEFAULT_ALIAS.equals(candidate)) continue;
            Path path = dir.resolve(candidate + ".json");
            if (path.equals(current) || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return path;
        }
    }
}
