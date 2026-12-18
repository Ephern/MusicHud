package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.gl.GlTextureMips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Texture filtering helpers shared by both render backends. */
public final class TextureSampling {
    private static final Set<GpuTexture> LINEAR =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final float MINIFY_THRESHOLD = 1.25f;

    private TextureSampling() {
    }

    public static @Nullable AbstractTexture textureOf(ResourceLocation location) {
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

    /** Switches the texture to bilinear filtering with clamped addressing. */
    public static void ensureLinear(@Nullable AbstractTexture texture) {
        GpuTexture gpu = texture == null ? null : texture.getTexture();
        if (gpu == null || !LINEAR.add(gpu)) {
            return;
        }
        texture.setFilter(true, false);
        texture.setClamp(true);
    }
}
