package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import indi.etern.musichud.client.ui.render.pipeline.SceneTextureRef;
import net.minecraft.client.renderer.texture.TextureHandle;

public final class BlazeTextureRefs {
    private BlazeTextureRefs() {
    }

    public static SceneTextureRef of(TextureHandle texture) {
        return new GpuTextureViewRef(texture.textureView());
    }
}
