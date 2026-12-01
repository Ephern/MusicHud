package indi.etern.musichud.client.ui.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import lombok.NonNull;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.LightTexture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

/**
 * A GUI quad with float geometry, explicit UVs and a per-vertex tint. Unlike vanilla
 * {@code BlitRenderState}, the destination is not snapped to whole GUI units.
 */
public final class SceneTexturedQuadRenderState implements GuiElementRenderState {
    private final RenderPipeline pipeline;
    private final TextureSetup textureSetup;
    private final Matrix3x2f pose;
    private final float x0;
    private final float y0;
    private final float x1;
    private final float y1;
    private final float u0;
    private final float v0;
    private final float u1;
    private final float v1;
    private final int color;
    @Nullable
    private final ScreenRectangle bounds;
    @Nullable
    private final ScreenRectangle scissor;

    public SceneTexturedQuadRenderState(@NonNull RenderPipeline pipeline,
                                        @NonNull TextureSetup textureSetup,
                                        @NonNull Matrix3x2f pose,
                                        float x0, float y0, float x1, float y1,
                                        float u0, float v0, float u1, float v1,
                                        int color,
                                        @Nullable ScreenRectangle bounds,
                                        @Nullable ScreenRectangle scissor) {
        this.pipeline = pipeline;
        this.textureSetup = textureSetup;
        this.pose = pose;
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
        this.u0 = u0;
        this.v0 = v0;
        this.u1 = u1;
        this.v1 = v1;
        this.color = color;
        this.bounds = bounds;
        this.scissor = scissor;
    }

    @Override
    public void buildVertices(VertexConsumer consumer, float z) {
        vertex(consumer, x0, y0, u0, v0, z);
        vertex(consumer, x0, y1, u0, v1, z);
        vertex(consumer, x1, y1, u1, v1, z);
        vertex(consumer, x1, y0, u1, v0, z);
    }

    private void vertex(VertexConsumer consumer, float x, float y, float u, float v, float z) {
        consumer.addVertexWith2DPose(pose, x, y, z)
                .setColor(color)
                .setUv(u, v)
                .setLight(LightTexture.FULL_BRIGHT);
    }

    @Override
    public @NotNull RenderPipeline pipeline() {
        return pipeline;
    }

    @Override
    public @NotNull TextureSetup textureSetup() {
        return textureSetup;
    }

    @Nullable
    @Override
    public ScreenRectangle scissorArea() {
        return scissor;
    }

    @Nullable
    @Override
    public ScreenRectangle bounds() {
        return bounds;
    }
}
