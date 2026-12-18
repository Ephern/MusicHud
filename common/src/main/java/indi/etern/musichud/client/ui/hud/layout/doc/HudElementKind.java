package indi.etern.musichud.client.ui.hud.layout.doc;

/** The functional HUD elements; {@link #TEXT} may appear multiple times. */
public enum HudElementKind {
    COVER("cover"),
    HEAD("head"),
    STATUS("status"),
    LYRICS("lyrics"),
    PROGRESS("progress"),
    TEXT("text");

    private final String id;

    HudElementKind(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public boolean isText() {
        return this == TEXT;
    }

    public boolean supportsRadius() {
        return this == COVER || this == PROGRESS;
    }

    public static HudElementKind byId(String id) {
        for (HudElementKind kind : values()) {
            if (kind.id.equals(id)) {
                return kind;
            }
        }
        return null;
    }

    /** Design-unit font size used when the style has no explicit {@code fontSize}. */
    public float defaultFontSize() {
        return switch (this) {
            case TEXT -> 7f;
            case LYRICS -> 6f;
            default -> 5.5f;
        };
    }

    /** Templates of the three fixed text elements from before text became a component. */
    public static String legacyTemplate(String id) {
        return switch (id) {
            case "title" -> "{name}";
            case "artists" -> "{artists} - {album}";
            case "playtime" -> "{play_time} / {total_time}";
            default -> null;
        };
    }
}
