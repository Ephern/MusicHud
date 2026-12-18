package indi.etern.musichud.client.ui.hud.layout;

/** Per-corner radii, ordered top-left, top-right, bottom-right, bottom-left. */
public record Corners(float topLeft, float topRight, float bottomRight, float bottomLeft) {
    public static final Corners NONE = new Corners(0, 0, 0, 0);

    public static Corners all(float radius) {
        return new Corners(radius, radius, radius, radius);
    }

    public Corners clamped(float width, float height) {
        float limit = Math.max(0, Math.min(width, height) / 2f);
        return new Corners(
                Math.clamp(topLeft, 0, limit),
                Math.clamp(topRight, 0, limit),
                Math.clamp(bottomRight, 0, limit),
                Math.clamp(bottomLeft, 0, limit));
    }

    public float max() {
        return Math.max(Math.max(topLeft, topRight), Math.max(bottomRight, bottomLeft));
    }
}
