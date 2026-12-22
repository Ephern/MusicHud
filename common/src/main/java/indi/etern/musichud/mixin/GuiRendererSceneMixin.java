package indi.etern.musichud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.commands.RenderPass;
import indi.etern.musichud.client.ui.render.HudEditorCapture;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.SceneRenderContext;
import indi.etern.musichud.client.ui.render.SceneRenderContextImpl;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.HudMeshBinding;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Only the main GUI frame drives the singleton scene context; other {@link GuiRenderer} instances
 * render their own state into offscreen targets.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererSceneMixin {
    @Shadow @Final private GuiRenderState renderState;

    @Unique
    private boolean music_hud$ownsFrame() {
        return SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && impl.ownsState(renderState);
    }

    @Inject(method = "prepare", at = @At("HEAD"))
    private void music_hud$beginGuiFrame(CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        RenderRuntime.getInstance().beginFrameStamp();
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private void music_hud$drawDeferredBackdrop(CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        RenderRuntime.getInstance().drawDeferredBackdrop();
    }

    @Redirect(method = "draw",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;processBlurEffect()V"))
    private void music_hud$captureBeforeUi(GameRenderer gameRenderer) {
        if (music_hud$ownsFrame() && HudEditorCapture.captureNow()) return;
        gameRenderer.processBlurEffect();
    }

    @Inject(method = "draw", at = @At("RETURN"))
    private void music_hud$captureWithoutUi(CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        HudEditorCapture.captureNow();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void music_hud$endGuiFrame(CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        ((SceneRenderContextImpl) SceneRenderContext.getCurrent()).endGuiFrame();
    }

    @Inject(method = "executeDraw", at = @At("HEAD"))
    private void music_hud$bindDrawUniforms(@Coerce Object draw, RenderPass pass, CallbackInfo ci) {
        if (!(SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl)) return;
        if (!impl.ownsState(renderState)) return;
        GuiRendererDrawAccessor accessor = (GuiRendererDrawAccessor) draw;
        impl.bindDrawUniforms(pass, accessor.music_hud$textureSetup(), accessor.music_hud$pipeline());
    }

    /** Keep vanilla's draw order, pipeline, scissor and samplers. Only replace the identity quad. */
    @WrapOperation(method = "executeDraw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/commands/RenderPass;drawIndexed(IIIII)V"))
    private void music_hud$drawResidentMesh(RenderPass pass, int indexCount, int instances,
                                             int firstIndex, int baseVertex, int baseInstance,
                                             Operation<Void> original, @Coerce Object draw,
                                             @Local StagedVertexBuffer.ExecuteInfo info) {
        if (indexCount == 6 && SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && impl.ownsState(renderState)) {
            HudMeshBinding mesh = impl.hudMesh(((GuiRendererDrawAccessor) draw).music_hud$textureSetup());
            if (mesh != null && mesh.tryDraw(pass, info.vertexBuffer(), info.indexBuffer(), info.indexType(),
                    () -> original.call(pass, mesh.indexCount(), instances, 0, 0, baseInstance))) {
                return;
            }
        }
        original.call(pass, indexCount, instances, firstIndex, baseVertex, baseInstance);
    }
}
