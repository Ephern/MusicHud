package indi.etern.musichud.client.ui.render;

import indi.etern.musichud.client.ui.screen.HudConfigScreen;
import net.minecraft.client.Minecraft;

/** Render-thread hand-off between screen extraction and the GUI submit hook. */
public final class HudEditorCapture {
    private static HudConfigScreen requested;

    private HudEditorCapture() {
    }

    public static void request(HudConfigScreen screen) {
        requested = screen;
    }

    public static void clear(HudConfigScreen screen) {
        if (requested == screen) {
            requested = null;
        }
    }

    public static boolean captureNow() {
        HudConfigScreen screen = requested;
        if (screen == null) return false;
        requested = null;
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.gui.screen() != screen) return false;
        screen.capturePreview();
        return true;
    }
}
