package indi.etern.musichud.client.ui.hud.layout;

/**
 * Size mode plus its value. {@code MATCH_PARENT} resolves to 0 when the parent axis is not
 * definite, so layouts stay valid while elements are hidden.
 */
public record SizeSpec(Mode mode, float value) {
    public enum Mode {
        FIXED,
        WRAP_CONTENT,
        MATCH_PARENT
    }

    public static final SizeSpec WRAP = new SizeSpec(Mode.WRAP_CONTENT, 0);
    public static final SizeSpec MATCH = new SizeSpec(Mode.MATCH_PARENT, 0);

    public static SizeSpec fixed(float value) {
        return new SizeSpec(Mode.FIXED, value);
    }
}
