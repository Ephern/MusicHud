package indi.etern.musichud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import icyllis.arc3d.engine.ImmediateContext;
import icyllis.arc3d.engine.Task;
import icyllis.arc3d.granite.Recording;
import icyllis.arc3d.opengl.GLDevice;
import icyllis.modernui.mc.UIManager;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.gpu.MidFrameCommit;
import indi.etern.musichud.client.ui.render.gpu.SceneBlurSlot;
import indi.etern.musichud.client.ui.render.interop.SceneInterop;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Execute only the partial recordings belonging to the main task being added. */
@SuppressWarnings("UnstableApiUsage")
@Mixin(UIManager.class)
public abstract class UIManagerMixin {
    @Unique
    private static final Logger music_hud$LOGGER = MusicHud.getLogger(UIManagerMixin.class);

    // Arc3D retains its current command buffer on failed submit. Do not record into it again.
    @Unique
    private ImmediateContext music_hud$failedContext;

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/engine/ImmediateContext;addTask(Licyllis/arc3d/engine/Task;)Z"))
    private boolean music_hud$runMidFrames(ImmediateContext context, Task task, Operation<Boolean> original,
                                           @Share("skipSubmit") LocalBooleanRef skipSubmit) {
        if (context == music_hud$failedContext) {
            if (task instanceof Recording main) MidFrameCommit.cancel(main);
            skipSubmit.set(true);
            return false;
        }
        music_hud$failedContext = null;
        if (task instanceof Recording main && !MidFrameCommit.run(main, commit -> music_hud$drawSegment(context, commit))) {
            // Let ModernUI close the main recording and release the layer through its normal path.
            skipSubmit.set(true);
            return false;
        }
        return original.call(context, task);
    }

    @Unique
    private boolean music_hud$drawSegment(ImmediateContext context, MidFrameCommit.Commit commit) {
        if (!context.addTask(commit.recording())) {
            music_hud$LOGGER.error("Failed to add a partial UI recording, batch={}", commit.batch());
            return false;
        }
        ((GLDevice) context.getDevice()).flushRenderCalls();
        if (!context.submit()) {
            music_hud$failedContext = context;
            music_hud$LOGGER.error("Partial UI submit failed, batch={}. Suspending this UI context.", commit.batch());
            return false;
        }
        try {
            SceneInterop.prepareGameGraphics();
            SceneBlurSlot.runAll(RenderRuntime.getInstance().gpu(), commit.batch());
        } finally {
            SceneInterop.restoreArc3d();
        }
        return true;
    }

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Licyllis/arc3d/engine/ImmediateContext;submit()Z"))
    private boolean music_hud$submitFrame(ImmediateContext context, Operation<Boolean> original,
                                         @Share("skipSubmit") LocalBooleanRef skipSubmit) {
        if (skipSubmit.get()) return false;
        if (original.call(context)) return true;
        music_hud$failedContext = context;
        music_hud$LOGGER.error("Main UI submit failed. Suspending this UI context.");
        return false;
    }
}
