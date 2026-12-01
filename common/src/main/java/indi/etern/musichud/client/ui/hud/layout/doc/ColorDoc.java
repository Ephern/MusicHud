package indi.etern.musichud.client.ui.hud.layout.doc;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Packed ARGB color written as {@code #AARRGGBB}. */
public record ColorDoc(int value) {
    public static @Nullable ColorDoc parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.length() != 9 || text.charAt(0) != '#') {
            return null;
        }
        try {
            return new ColorDoc((int) Long.parseLong(text.substring(1), 16));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String format() {
        return format(value);
    }

    public static String format(int value) {
        return String.format(Locale.ROOT, "#%08X", value);
    }
}
