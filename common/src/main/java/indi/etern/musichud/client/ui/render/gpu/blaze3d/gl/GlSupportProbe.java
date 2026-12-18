package indi.etern.musichud.client.ui.render.gpu.blaze3d.gl;

import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.modernui.mc.b3d.GlTexture_Wrapped;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.Blaze3dBackends;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

final class GlSupportProbe {
    private static Boolean halfFloatColorBuffer;

    private GlSupportProbe() {
    }

    static boolean supportsHalfFloatColorBuffer(GpuDevice device) {
        RenderSystem.assertOnRenderThread();
        if (!Blaze3dBackends.isOpenGl(device)) {
            return false;
        }
        if (halfFloatColorBuffer != null) {
            return halfFloatColorBuffer;
        }
        boolean supported = false;
        int texture = 0;
        int framebuffer = 0;
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GlStateManager state = GlTexture_Wrapped.stateManager();
        try {
            GlStateManager.clearGlErrors();
            texture = state._genTexture();
            state._bindTexture(texture);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, 1, 1, 0,
                    GL11.GL_RGBA, GL30.GL_HALF_FLOAT, (ByteBuffer) null);
            if (GL11.glGetError() == GL11.GL_NO_ERROR) {
                framebuffer = GL30.glGenFramebuffers();
                state._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                        GL11.GL_TEXTURE_2D, texture, 0);
                supported = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER)
                        == GL30.GL_FRAMEBUFFER_COMPLETE;
            }
        } catch (RuntimeException | Error ignored) {
        } finally {
            state._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            state._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            if (framebuffer != 0) {
                GL30.glDeleteFramebuffers(framebuffer);
            }
            state._bindTexture(previousTexture);
            if (texture != 0) {
                state._deleteTexture(texture);
            }
        }
        halfFloatColorBuffer = supported;
        return supported;
    }
}
