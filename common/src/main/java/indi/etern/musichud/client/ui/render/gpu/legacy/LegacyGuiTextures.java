package indi.etern.musichud.client.ui.render.gpu.legacy;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import indi.etern.musichud.client.ui.render.pipeline.SceneTextureRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

public final class LegacyGuiTextures {
    private LegacyGuiTextures() {
    }

    public static void flush(GuiGraphics graphics) {
        // GuiGraphics.flush enables depth testing unconditionally on exit.
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        try {
            graphics.flush();
        } finally {
            if (depth) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
        }
    }

    public static @Nullable SceneTextureRef resolve(String path, int sourceWidth, int sourceHeight,
                                                    int layoutWidth, int layoutHeight,
                                                    float destinationWidth, float destinationHeight) {
        ResourceLocation location = path == null ? null : ResourceLocation.tryParse(path);
        if (location == null) return null;
        var texture = GlTextureSampling.textureOf(location);
        if (texture == null) return null;
        GlTextureSampling.prepareBlit(location, sourceWidth, sourceHeight, layoutWidth, layoutHeight,
                destinationWidth, destinationHeight, (float) Minecraft.getInstance().getWindow().getGuiScale());
        return new LegacyTextureRef(texture.getId());
    }

    public static void draw(GuiGraphics graphics, SceneTextureRef texture,
                            float x0, float y0, float x1, float y1,
                            float u0, float v0, float u1, float v1, int color) {
        flush(graphics);
        var pose = graphics.pose().last().pose();
        int previous = RenderSystem.getShaderTexture(0);
        var shader = RenderSystem.getShader();
        try (var ignored = LegacyGlStateScope.capture()) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, ((LegacyTextureRef) texture).id());
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            buffer.addVertex(pose, x0, y0, 0).setUv(u0, v0).setColor(color);
            buffer.addVertex(pose, x0, y1, 0).setUv(u0, v1).setColor(color);
            buffer.addVertex(pose, x1, y1, 0).setUv(u1, v1).setColor(color);
            buffer.addVertex(pose, x1, y0, 0).setUv(u1, v0).setColor(color);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            // The scope restores the caller's VAO; BufferUploader's cached immediate buffer is stale.
            BufferUploader.invalidate();
            RenderSystem.setShaderTexture(0, previous);
            RenderSystem.setShader(() -> shader);
        }
    }
}
