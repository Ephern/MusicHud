package indi.etern.musichud.client.ui.render.gpu.blaze3d.gl;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.textures.GpuTexture;
import indi.etern.musichud.MusicHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Mip chains for textures sampled minified, nearest again once they are magnified. */
public final class GlTextureSampling {
    private static final Logger LOGGER = MusicHud.getLogger(GlTextureSampling.class);
    private static final Set<GpuTexture> PREPARED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<GpuTexture> FAILED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<GpuTexture, Mode> MODES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final float MINIFY_THRESHOLD = 1.25f;

    private enum Mode {
        NEAREST, LINEAR, TRILINEAR
    }

    private GlTextureSampling() {
    }

    public static @Nullable AbstractTexture textureOf(ResourceLocation location) {
        try {
            return Minecraft.getInstance().getTextureManager().getTexture(location);
        } catch (RuntimeException missing) {
            return null;
        }
    }

    /** Picks trilinear minification or nearest magnification for a quad at a physical pixel size. */
    public static void prepareTexture(@Nullable AbstractTexture texture,
                                      float sourceTexelsWide, float sourceTexelsHigh,
                                      float destinationPixelsWide, float destinationPixelsHigh) {
        GpuTexture gpu = texture == null ? null : texture.getTexture();
        if (gpu == null || destinationPixelsWide <= 0f || destinationPixelsHigh <= 0f) {
            return;
        }
        if (sourceTexelsWide >= destinationPixelsWide * MINIFY_THRESHOLD
                || sourceTexelsHigh >= destinationPixelsHigh * MINIFY_THRESHOLD) {
            enableTrilinear(texture);
        } else {
            restoreMagnification(texture);
        }
    }

    /** Switches the texture to bilinear filtering with clamped addressing. */
    public static void ensureLinear(@Nullable AbstractTexture texture) {
        GpuTexture gpu = texture == null ? null : texture.getTexture();
        if (gpu == null || MODES.get(gpu) == Mode.LINEAR) {
            return;
        }
        texture.setFilter(true, false);
        texture.setClamp(true);
        MODES.put(gpu, Mode.LINEAR);
    }

    /** Generates the mip chain and switches to trilinear minification. */
    public static void enableTrilinear(@Nullable AbstractTexture texture) {
        GpuTexture gpu = texture == null ? null : texture.getTexture();
        GpuTexture real = gpu == null ? null : NeoForgeValidationBridge.unwrap(gpu);
        if (!(real instanceof GlTexture gl) || gl.isClosed()) {
            return;
        }
        if (FAILED.contains(gpu) || MODES.get(gpu) == Mode.TRILINEAR) {
            return;
        }
        int id = gl.glId();
        int previousBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(id);
            if (!PREPARED.contains(gpu)) {
                clearGlErrors();
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    FAILED.add(gpu);
                    LOGGER.debug("No mip chain for texture {} ({}x{})",
                            id, gl.getWidth(0), gl.getHeight(0));
                    return;
                }
                int levels = 32 - Integer.numberOfLeadingZeros(
                        Math.max(1, Math.max(gl.getWidth(0), gl.getHeight(0))));
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL,
                        Math.max(0, levels - 1));
                PREPARED.add(gpu);
                LOGGER.debug("Trilinear sampling enabled for texture {} ({}x{})",
                        id, gl.getWidth(0), gl.getHeight(0));
            }
            texture.setFilter(true, true);
            gl.flushModeChanges(GL11.GL_TEXTURE_2D);
            MODES.put(gpu, Mode.TRILINEAR);
        } catch (RuntimeException failure) {
            FAILED.add(gpu);
            LOGGER.debug("While generating a mip chain for texture " + id, failure);
        } finally {
            GlStateManager._bindTexture(previousBinding);
        }
    }

    /**
     * Magnified blits must not inherit the trilinear filter a previous minified blit left behind,
     * otherwise a small layout blurs the texture until it is reloaded.
     */
    private static void restoreMagnification(@Nullable AbstractTexture texture) {
        GpuTexture gpu = texture == null ? null : texture.getTexture();
        if (gpu == null || MODES.get(gpu) != Mode.TRILINEAR) {
            return;
        }
        GpuTexture real = NeoForgeValidationBridge.unwrap(gpu);
        if (!(real instanceof GlTexture gl) || gl.isClosed()) {
            return;
        }
        int previousBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(gl.glId());
            texture.setFilter(false, false);
            gl.flushModeChanges(GL11.GL_TEXTURE_2D);
            MODES.put(gpu, Mode.NEAREST);
        } catch (RuntimeException failure) {
            MODES.remove(gpu);
            LOGGER.debug("While restoring nearest sampling for texture " + gl.glId(), failure);
        } finally {
            GlStateManager._bindTexture(previousBinding);
        }
    }

    private static void clearGlErrors() {
        //noinspection StatementWithEmptyBody
        while (GL11.glGetError() != GL11.GL_NO_ERROR) {
        }
    }
}
