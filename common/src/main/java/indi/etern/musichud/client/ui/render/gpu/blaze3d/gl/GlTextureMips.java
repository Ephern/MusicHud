package indi.etern.musichud.client.ui.render.gpu.blaze3d.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import icyllis.modernui.mc.b3d.GlTexture_Wrapped;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.Blaze3dBackends;
import net.minecraft.client.renderer.texture.TextureHandle;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** OpenGL-only mip chain generation for textures sampled minified. */
public final class GlTextureMips {
    private static final Logger LOGGER = MusicHud.getLogger(GlTextureMips.class);
    private static final Set<GpuTexture> PREPARED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<GpuTexture> FAILED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private GlTextureMips() {
    }

    /** Generates the mip chain for an OpenGL texture. */
    public static void enableTrilinear(@Nullable TextureHandle texture) {
        if (!Blaze3dBackends.isOpenGl(RenderSystem.getDevice())) {
            return;
        }
        GpuTextureView view = texture == null ? null : texture.textureView();
        GpuTexture gpu = view == null ? null : view.texture();
        if (gpu == null || gpu.isClosed()) {
            return;
        }
        GpuTexture real = NeoForgeValidationBridge.unwrap(gpu);
        int id = NeoForgeValidationBridge.glTextureId(real);
        if (id <= 0) {
            return;
        }
        if (PREPARED.contains(gpu) || FAILED.contains(gpu) || gpu.getMipLevels() <= 1) {
            return;
        }
        GlStateManager state = GlTexture_Wrapped.stateManager();
        int previousBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            state._bindTexture(id);
            clearGlErrors();
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                FAILED.add(gpu);
                LOGGER.debug("No mip chain for texture {} ({}x{})",
                        id, gpu.getWidth(0), gpu.getHeight(0));
                return;
            }
            PREPARED.add(gpu);
            LOGGER.debug("Trilinear sampling enabled for texture {} ({}x{})",
                    id, gpu.getWidth(0), gpu.getHeight(0));
        } catch (RuntimeException failure) {
            FAILED.add(gpu);
            LOGGER.debug("While generating a mip chain for texture " + id, failure);
        } finally {
            state._bindTexture(previousBinding);
        }
    }

    private static void clearGlErrors() {
        //noinspection StatementWithEmptyBody
        while (GL11.glGetError() != GL11.GL_NO_ERROR) {
        }
    }
}
