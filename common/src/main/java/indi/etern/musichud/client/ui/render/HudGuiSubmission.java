package indi.etern.musichud.client.ui.render;

import com.mojang.blaze3d.systems.RenderSystem;
import indi.etern.musichud.mixin.GameRendererSceneAccessor;
import indi.etern.musichud.mixin.GuiGraphicsSceneAccessor;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.fog.FogRenderer;

/** Render-thread only. Split the main GUI queue just before ModernUI samples the editor background. */
public final class HudGuiSubmission {
    @Getter
    private static boolean submitting;

    private HudGuiSubmission() {
    }

    @SuppressWarnings("resource")
    public static boolean submitPreview(Minecraft minecraft, GuiGraphics graphics) {
        RenderSystem.assertOnRenderThread();
        GameRendererSceneAccessor game = (GameRendererSceneAccessor) minecraft.gameRenderer;
        if (submitting || ((GuiGraphicsSceneAccessor) graphics).music_hud$guiRenderState()
                != game.music_hud$guiRenderState()) {
            return false;
        }
        var fog = game.music_hud$fogRenderer().getBuffer(FogRenderer.FogMode.NONE);
        submitting = true;
        try {
            // Vanilla resets the queue here. Screen will add the next stratum for the UI blit.
            game.music_hud$guiRenderer().render(fog);
        } finally {
            submitting = false;
        }
        // The next submission starts over at the first GUI depth, as after vanilla's blur split.
        var depth = minecraft.getMainRenderTarget().getDepthTexture();
        if (depth != null) {
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depth, 1.0);
        }
        return true;
    }
}
