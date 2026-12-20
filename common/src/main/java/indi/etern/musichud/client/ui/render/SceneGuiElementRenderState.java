package indi.etern.musichud.client.ui.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import lombok.NonNull;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

import java.util.function.DoubleConsumer;

public class SceneGuiElementRenderState implements GuiElementRenderState {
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
    public void buildVertices(@NotNull VertexConsumer consumer, float z) {
        if (backgroundDepth != null) {
            // Vanilla assigns z here, after extraction. Keep one identity quad for ordering,
            // scissoring and the no-mesh fallback. Resident vertices use the same UV layout.
            backgroundDepth.accept(z);
            consumer.addVertex(1, 0, z).setUv(1, 0);
            consumer.addVertex(0, 0, z).setUv(0, 0);
            consumer.addVertex(0, 1, z).setUv(0, 1);
            consumer.addVertex(1, 1, z).setUv(1, 1);
            return;
        }
        float left = -width / 2f;
        float right = width / 2f;
        float top = -height / 2f;
        float bottom = height / 2f;
        consumer.addVertexWith2DPose(pose, right, bottom, z).setColor(-1);
        consumer.addVertexWith2DPose(pose, right, top, z).setColor(-1);
        consumer.addVertexWith2DPose(pose, left, top, z).setColor(-1);
        consumer.addVertexWith2DPose(pose, left, bottom, z).setColor(-1);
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
