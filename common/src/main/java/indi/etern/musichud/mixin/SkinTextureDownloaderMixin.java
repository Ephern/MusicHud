package indi.etern.musichud.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import indi.etern.musichud.client.utils.image.PlayerHeadPixels;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(SkinTextureDownloader.class)
public class SkinTextureDownloaderMixin {
    // Vanilla has normalized legacy skins here and closes the image in the queued upload.
    @Inject(method = "registerTextureInManager", at = @At("HEAD"))
    private void music_hud$captureHead(ClientAsset.Texture texture, NativeImage contents,
                                       CallbackInfoReturnable<CompletableFuture<ClientAsset.Texture>> cir) {
        PlayerHeadPixels.capture(texture.texturePath(), contents);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void music_hud$releaseHeads(CallbackInfo ci) {
        PlayerHeadPixels.clear();
    }
}
