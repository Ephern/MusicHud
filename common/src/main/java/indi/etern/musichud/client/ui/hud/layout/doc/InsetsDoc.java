package indi.etern.musichud.client.ui.hud.layout.doc;

/** Four-sided insets in design units (padding / margin). */
public record InsetsDoc(Length left, Length top, Length right, Length bottom) {
    public static final InsetsDoc NONE =
            new InsetsDoc(Length.ZERO, Length.ZERO, Length.ZERO, Length.ZERO);

    public static InsetsDoc all(Length value) {
        return new InsetsDoc(value, value, value, value);
    }
}
