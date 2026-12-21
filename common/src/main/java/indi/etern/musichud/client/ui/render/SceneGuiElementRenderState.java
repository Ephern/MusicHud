package indi.etern.musichud.client.ui.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import lombok.NonNull;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

import java.util.function.DoubleConsumer;

public class SceneGuiElementRenderState implements GuiElementRenderState {
    // 26.2 has no z parameter; addVertexWith2DPose writes z = 0.
    private static final float HUD_DEPTH_Z = 0f;

    private final RenderPipeline pipeline;
    private final TextureSetup textureSetup;
    private final Matrix3x2f pose;
    private final @Nullable DoubleConsumer backgroundDepth;
    private final float width;
    private final float height;
    @Nullable
    private final ScreenRectangle bounds;
    @Nullable
    private final ScreenRectangle scissor;

    public SceneGuiElementRenderState(@NonNull RenderPipeline pipeline,
                                    @NonNull TextureSetup textureSetup,
                                    @NonNull Matrix3x2f pose,
                                    float width,
                                    float height,
                                    @Nullable ScreenRectangle bounds,
                                    @Nullable ScreenRectangle scissor,
                                    @Nullable DoubleConsumer backgroundDepth) {
        this.backgroundDepth = backgroundDepth;
        this.pipeline = pipeline;
        this.textureSetup = textureSetup;
        this.pose = pose;
        this.width = width;
        this.height = height;
        this.bounds = bounds;
        this.scissor = scissor;
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        if (backgroundDepth != null) {
            // Keep one identity quad for ordering, scissoring and the no-mesh fallback. Resident
            // vertices use the same UV layout.
            backgroundDepth.accept(HUD_DEPTH_Z);
            consumer.addVertex(1, 0, HUD_DEPTH_Z).setUv(1, 0);
            consumer.addVertex(0, 0, HUD_DEPTH_Z).setUv(0, 0);
            consumer.addVertex(0, 1, HUD_DEPTH_Z).setUv(0, 1);
            consumer.addVertex(1, 1, HUD_DEPTH_Z).setUv(1, 1);
            return;
        }
        float left = -width / 2f;
        float right = width / 2f;
        float top = -height / 2f;
        float bottom = height / 2f;
        consumer.addVertexWith2DPose(pose, right, bottom).setColor(-1);
        consumer.addVertexWith2DPose(pose, right, top).setColor(-1);
        consumer.addVertexWith2DPose(pose, left, top).setColor(-1);
        consumer.addVertexWith2DPose(pose, left, bottom).setColor(-1);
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
