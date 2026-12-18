package indi.etern.musichud.client.ui.render.gpu;

import icyllis.arc3d.sketch.Image;
import org.jetbrains.annotations.Nullable;

/** Cross-frame scene snapshot shared only while the HUD editor is active. */
public final class HudEditorBackground {
    private static volatile PublishedSceneTexture source;

    private HudEditorBackground() {
    }

    public static void attach(PublishedSceneTexture background) {
        source = background;
    }

    public static void detach(PublishedSceneTexture background) {
        if (source == background) {
            source = null;
        }
    }

    public static @Nullable Image image() {
        PublishedSceneTexture current = source;
        return current == null ? null : current.image();
    }
}
