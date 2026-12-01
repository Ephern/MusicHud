package indi.etern.musichud.client.ui.hud.layout.doc;

/**
 * Per-box backdrop settings. Negative {@code mix} / {@code blackOverlay} / {@code darken} / {@code blur}
 * use the configured defaults; negative {@code vividnessMix} means 0.
 */
public record BackgroundDoc(float mix, float vividnessMix, float blackOverlay, float darken,
                            float blur) {
    public static final BackgroundDoc DEFAULT = new BackgroundDoc(-1f, -1f, -1f, -1f, -1f);

    public BackgroundDoc withMix(float value) {
        return new BackgroundDoc(value, vividnessMix, blackOverlay, darken, blur);
    }

    public BackgroundDoc withVividnessMix(float value) {
        return new BackgroundDoc(mix, value, blackOverlay, darken, blur);
    }

    public BackgroundDoc withBlackOverlay(float value) {
        return new BackgroundDoc(mix, vividnessMix, value, darken, blur);
    }

    public BackgroundDoc withDarken(float value) {
        return new BackgroundDoc(mix, vividnessMix, blackOverlay, value, blur);
    }

    public BackgroundDoc withBlur(float value) {
        return new BackgroundDoc(mix, vividnessMix, blackOverlay, darken, value);
    }
}
