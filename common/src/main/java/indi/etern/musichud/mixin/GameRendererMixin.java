package indi.etern.musichud.mixin;

import indi.etern.musichud.client.ui.render.RenderRuntime;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void music_hud$beginFrameStamp(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        RenderRuntime.getInstance().beginFrameStamp();
    }
}
