package indi.etern.musichud.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import indi.etern.musichud.client.ui.render.HudGuiSubmission;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.SceneRenderContext;
import indi.etern.musichud.client.ui.render.SceneRenderContextImpl;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.Blaze3dBackends;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.HudMeshBinding;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.renderer.MappableRingBuffer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Only the main GUI frame drives the singleton scene context; other {@link GuiRenderer} instances
 * render their own state into offscreen targets.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererSceneMixin {
    @Shadow @Final
    GuiRenderState renderState;

    @Unique
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean music_hud$ownsFrame() {
        return SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && impl.ownsState(renderState);
    }

    // GuiRenderer rotates every vertex ring per submission. With two submissions per frame,
    // the next foreground can overwrite the previous preview because VulkanMod fences never wait.
    @Unique
    private Map<VertexFormat, MappableRingBuffer> music_hud$previewBuffers;

    @ModifyExpressionValue(method = {"ensureVertexBufferSizes", "recordDraws", "render"},
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/render/GuiRenderer;vertexBuffers:Ljava/util/Map;", opcode = Opcodes.GETFIELD))
    private Map<VertexFormat, MappableRingBuffer> music_hud$selectVertexBuffers(
            Map<VertexFormat, MappableRingBuffer> original) {
        if (!HudGuiSubmission.isSubmitting() || !music_hud$ownsFrame()
                || !Blaze3dBackends.isVulkanModDevice(RenderSystem.getDevice())) {
            return original;
        }
        if (music_hud$previewBuffers == null) music_hud$previewBuffers = new HashMap<>();
        return music_hud$previewBuffers;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void music_hud$closePreviewBuffers(CallbackInfo ci) {
        if (music_hud$previewBuffers == null) return;
        music_hud$previewBuffers.values().forEach(MappableRingBuffer::close);
        music_hud$previewBuffers = null;
    }

    @Inject(method = "prepare", at = @At("HEAD"))
    private void music_hud$beginGuiFrame(CallbackInfo ci) {
        if (!music_hud$ownsFrame() || HudGuiSubmission.isSubmitting()) return;
        RenderRuntime.getInstance().beginFrameStamp();
    }

    /** The world is already in the main target here and the GUI ranges are not drawn yet. */
    @Inject(method = "draw", at = @At("HEAD"))
    private void music_hud$drawDeferredBackdrop(GpuBufferSlice fog, CallbackInfo ci) {
        if (!music_hud$ownsFrame()) return;
        RenderRuntime.getInstance().drawDeferredBackdrop();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void music_hud$endGuiFrame(GpuBufferSlice fog, CallbackInfo ci) {
        // Keep slices and their storage alive until vanilla finishes the second submission.
        if (!music_hud$ownsFrame() || HudGuiSubmission.isSubmitting()) return;
        SceneRenderContext.getCurrent().endGuiFrame();
    }

    @Inject(method = "executeDraw", at = @At("HEAD"))
    private void music_hud$bindDrawUniforms(@Coerce Object draw, RenderPass pass, GpuBuffer indexBuffer,
                                            VertexFormat.IndexType indexType, CallbackInfo ci) {
        if (!(SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl)) return;
        if (!impl.ownsState(renderState)) return;
        GuiRendererDrawAccessor accessor = (GuiRendererDrawAccessor) draw;
        impl.bindDrawUniforms(pass, accessor.music_hud$textureSetup(), accessor.music_hud$pipeline());
    }

    /** Keep vanilla's draw order, pipeline, scissor and samplers. Only replace the identity quad. */
    @WrapOperation(method = "executeDraw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderPass;drawIndexed(IIII)V"))
    private void music_hud$drawResidentMesh(RenderPass pass, int baseVertex, int firstIndex,
                                             int indexCount, int instances, Operation<Void> original,
                                             @Coerce Object draw, RenderPass guiPass, GpuBuffer indexBuffer,
                                             VertexFormat.IndexType indexType) {
        if (indexCount == 6 && SceneRenderContext.getCurrent() instanceof SceneRenderContextImpl impl
                && impl.ownsState(renderState)) {
            GuiRendererDrawAccessor accessor = (GuiRendererDrawAccessor) draw;
            HudMeshBinding mesh = impl.hudMesh(accessor.music_hud$textureSetup());
            if (mesh != null && mesh.tryDraw(pass, accessor.music_hud$vertexBuffer(), indexBuffer, indexType,
                    instances, () -> original.call(pass, 0, 0, mesh.indexCount(), instances))) {
                return;
            }
        }
        original.call(pass, baseVertex, firstIndex, indexCount, instances);
    }
}
