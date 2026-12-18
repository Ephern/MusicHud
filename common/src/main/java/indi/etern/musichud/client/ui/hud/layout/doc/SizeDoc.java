package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.SizeSpec;

/**
 * Size of one axis. {@code min}/{@code max} are only meaningful for {@code wrap} and {@code match};
 * the validator rejects them on {@code fixed}.
 */
public record SizeDoc(SizeSpec.Mode mode, Length value, Length min, Length max) {
    public static final SizeDoc WRAP = new SizeDoc(SizeSpec.Mode.WRAP_CONTENT, null, null, null);
    public static final SizeDoc MATCH = new SizeDoc(SizeSpec.Mode.MATCH_PARENT, null, null, null);

    public static SizeDoc fixed(Length value) {
        return new SizeDoc(SizeSpec.Mode.FIXED, value, null, null);
    }

    public boolean isFixed() {
        return mode == SizeSpec.Mode.FIXED;
    }
}
