package indi.etern.musichud.client.ui.screen;

import icyllis.modernui.graphics.RectF;

/** Implemented by screens that draw the HUD themselves (layout editor preview). */
public interface HudPreviewHost {
    boolean ownsHudPreview();

    /** Canvas rect in GUI units, or {@code null} while the layout is not ready. */
    RectF previewCanvasGui();
}
