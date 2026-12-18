package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import indi.etern.musichud.client.ui.render.gpu.SceneSampling;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.gl.GlTextureMips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

public final class TextureSampling {
    private static final float MINIFY_THRESHOLD = 1.25f;

    private TextureSampling() {
    }

    public static @Nullable TextureHandle textureOf(Identifier location) {
        try {
            return Minecraft.getInstance().getTextureManager().getTexture(location);
        } catch (RuntimeException missing) {
            return null;
        }
    }

    public static SceneSampling selectSampling(float sourceTexelsWide, float sourceTexelsHigh,
                                               float destinationPixelsWide, float destinationPixelsHigh) {
        if (destinationPixelsWide <= 0f || destinationPixelsHigh <= 0f) {
            return SceneSampling.LINEAR;
        }
        return sourceTexelsWide >= destinationPixelsWide * MINIFY_THRESHOLD
                || sourceTexelsHigh >= destinationPixelsHigh * MINIFY_THRESHOLD
                ? SceneSampling.LINEAR : SceneSampling.NEAREST;
    }

    /** Generates an OpenGL mip chain for textures entering the minified path. */
    public static void prepareMips(@Nullable TextureHandle texture) {
        GlTextureMips.enableTrilinear(texture);
    }

    /** No-op; sampling is selected at bind time. */
    public static void ensureLinear(@Nullable TextureHandle texture) {
    }
}
