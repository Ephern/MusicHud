package indi.etern.musichud.client.ui.hud.layout.doc;

/** Supplies the rendered size of text elements, used for {@code wrap} sizing. */
public interface HudTextMetrics {
    float displayWidth(String text, float fontSizePx);

    /** Height the lyrics element needs for the lines currently displayed. */
    float lyricsHeight(float line1Px, float line2Px, float lineSpacingPx);
}
