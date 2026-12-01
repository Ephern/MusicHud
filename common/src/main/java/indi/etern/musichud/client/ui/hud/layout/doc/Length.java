package indi.etern.musichud.client.ui.hud.layout.doc;

/** A design length: {@code du} scales with the layout scale, {@code px} does not. */
public record Length(float value, Unit unit) {
    public enum Unit {
        DU,
        PX
    }

    public static final Length ZERO = new Length(0, Unit.DU);

    public static Length du(float value) {
        return new Length(value, Unit.DU);
    }

    public static Length px(float value) {
        return new Length(value, Unit.PX);
    }

    public float toPx(float scale) {
        return unit == Unit.PX ? value : value * scale;
    }

    /** Parses {@code 4}, {@code "4du"} and {@code "2px"}; unknown text yields {@code null}. */
    public static Length parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim().toLowerCase(java.util.Locale.ROOT);
        try {
            if (text.endsWith("px")) {
                return px(Float.parseFloat(text.substring(0, text.length() - 2)));
            }
            if (text.endsWith("du")) {
                return du(Float.parseFloat(text.substring(0, text.length() - 2)));
            }
            return du(Float.parseFloat(text));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
