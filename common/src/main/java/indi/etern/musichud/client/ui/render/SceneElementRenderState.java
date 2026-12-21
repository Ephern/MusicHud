package indi.etern.musichud.client.ui.render;

import indi.etern.musichud.client.ui.render.pipeline.ScenePipeline;
import indi.etern.musichud.client.ui.render.pipeline.Std140Writer;
import indi.etern.musichud.client.ui.render.pipeline.SceneTextureSetup;
import indi.etern.musichud.client.ui.render.pipeline.SceneUniform;
import indi.etern.musichud.client.utils.ui.UniformDataUtils;
import indi.etern.musichud.client.ui.render.gpu.SceneMesh;
import lombok.NonNull;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

public record SceneElementRenderState(
        @NonNull ScenePipeline pipeline,
        @NonNull SceneTextureSetup textureSetup,
        @NonNull Matrix3x2f pose,
        float width,
        float height,
        @Nullable ScreenRectangle bounds,
        @Nullable SceneMesh mesh,
        SceneUniform[] uniforms
) {
    public SceneElementRenderState(@NonNull ScenePipeline pipeline,
                          @NonNull SceneTextureSetup textureSetup,
                          @NonNull Matrix3x2f pose,
                          @NonNull SceneStyle hudStyle,
                          SceneUniform... uniforms) {
        this(pipeline, textureSetup, pose, hudStyle.getWidth(), hudStyle.getHeight(),
                UniformDataUtils.getBounds(-hudStyle.getWidth() / 2f, -hudStyle.getHeight() / 2f, hudStyle.getWidth() / 2f, hudStyle.getHeight() / 2f, pose),
                null, uniforms);
    }

    public record HudTransform(Matrix3x2f pose) implements SceneUniform {
        @Override
        public String getUBOName() {
            return "MHHudTransform";
        }

        @Override
        public int getUBOSize() {
            return 8 * Float.BYTES;
        }

        @Override
        public void write(Std140Writer writer) {
            writer.putVec4(pose.m00(), pose.m10(), pose.m20(), 0f);
            writer.putVec4(pose.m01(), pose.m11(), pose.m21(), 0f);
        }
    }

    public SceneElementRenderState withMesh(@Nullable SceneMesh mesh) {
        return new SceneElementRenderState(pipeline, textureSetup, pose, width, height, bounds, mesh, uniforms);
    }
}
