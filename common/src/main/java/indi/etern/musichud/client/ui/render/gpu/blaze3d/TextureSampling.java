package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.gl.GlTextureMips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Texture filtering helpers shared by both render backends. */
public final class TextureSampling {
    private static final float MINIFY_THRESHOLD = 1.25f;

    private TextureSampling() {
    }

    public static @Nullable AbstractTexture textureOf(Identifier location) {
        try {
            return Minecraft.getInstance().getTextureManager().getTexture(location);
        } catch (RuntimeException missing) {
            return null;
        }
    }

    public static void prepareTexture(AbstractTexture texture, float texelsWide, float texelsHigh,
                                      float destinationWidth, float destinationHeight) {
        if (texelsWide >= destinationWidth * MINIFY_THRESHOLD
                || texelsHigh >= destinationHeight * MINIFY_THRESHOLD) {
            if (Blaze3dBackends.isOpenGl(RenderSystem.getDevice())) {
                GlTextureMips.enableTrilinear(texture);
            }
        }
    }

    /** Kept for callers that want bilinear sampling; 1.21.11 picks the sampler at the bind site. */
    public static void ensureLinear(@Nullable AbstractTexture texture) {
    }
}
