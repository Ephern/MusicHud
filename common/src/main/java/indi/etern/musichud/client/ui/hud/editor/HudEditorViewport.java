package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Choreographer;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.utils.ui.HudRootPlacement;
import indi.etern.musichud.client.utils.ui.SpringValue;
import indi.etern.musichud.interfaces.ClientConfig;
import net.minecraft.client.Minecraft;

import java.util.Locale;

final class HudEditorViewport {
    private static final float MIN_VIEW_SCALE = 0.1f;
    private static final float MAX_VIEW_SCALE = 6f;
    /** Fit leaves ~10% margin per canvas axis: the HUD may use at most 80% of each dimension. */
    private static final float FIT_FILL = 0.8f;
    private static final float FIT_PADDING_GUI = 4f;
    private static final float PAN_KEEP_VISIBLE_GUI = 40f;
    private static final long TRANSITION_MS = 400;
    private static final float TRANSITION_RESPONSE_SECONDS = TRANSITION_MS / 1000f;
    private static final float ZOOM_RESPONSE_SECONDS = 0.5f;
    private static final float ZOOM_DAMPING = 1f;
    private static final float ZOOM_SCALE_EPSILON = 0.001f;
    private static final float ZOOM_SCALE_VELOCITY_EPSILON = 0.01f;
    private static final float ZOOM_POSITION_EPSILON = 0.1f;
    private static final float ZOOM_POSITION_VELOCITY_EPSILON = 1f;
    private final RectF canvasGui = new RectF();
    private final SpringValue zoomScale = new SpringValue(ZOOM_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final SpringValue zoomLeft = new SpringValue(ZOOM_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final SpringValue zoomTop = new SpringValue(ZOOM_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final Choreographer.FrameCallback zoomFrame = this::advanceZoom;
    private final SpringValue transitionScale = new SpringValue(TRANSITION_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final SpringValue transitionLeft = new SpringValue(TRANSITION_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final SpringValue transitionTop = new SpringValue(TRANSITION_RESPONSE_SECONDS, ZOOM_DAMPING);
    private final Choreographer.FrameCallback transitionFrame = this::advanceTransition;
    private boolean transitionAnimating;
    private float transitionTargetMultiplier;
    private float transitionTargetLeft;
    private float transitionTargetTop;
    private Runnable transitionEnd;
    private boolean enterRequested;
    private boolean entered;
    private boolean zoomAnimating;
    private float zoomTargetMultiplier = 1f;
    private float zoomTargetLeft = Float.NaN;
    private float zoomTargetTop = Float.NaN;
    private float viewLeft = Float.NaN;
    private float viewTop = Float.NaN;

    private final HudEditorSession session;
    private final HudScene scene;
    private final LayoutCanvasOverlay canvas;
    private final TextView scaleLabel;

    HudEditorViewport(HudEditorSession session, HudScene scene, LayoutCanvasOverlay canvas, TextView scaleLabel) {
        this.session = session;
        this.scene = scene;
        this.canvas = canvas;
        this.scaleLabel = scaleLabel;
    }

    void layout(HudEditorPanelHost host) {
        float scale = guiScale();
        RectF canvasRect = scale > 0 ? host.canvasRectGui(scale) : null;
        if (canvasRect != null && canvasRect.width() > 0 && canvasRect.height() > 0) {
            canvasGui.set(canvasRect);
        }
        if (entered && !transitionAnimating && session.snapshot != null && session.snapshot.hudRect() != null
                && Float.isFinite(viewLeft) && Float.isFinite(viewTop)) {
            float oldLeft = viewLeft;
            float oldTop = viewTop;
            float clampedLeft = clampViewLeft(viewLeft);
            float clampedTop = clampViewTop(viewTop);
            if (clampedLeft != oldLeft || clampedTop != oldTop) {
                viewLeft = clampedLeft;
                viewTop = clampedTop;
                scene.setPreviewPlacement(clampedLeft, clampedTop);
                shiftZoomTargets(clampedLeft - oldLeft, clampedTop - oldTop);
            }
            clampZoomTargets();
        }
        if (!enterRequested && canvasGui.width() > 0 && canvasGui.height() > 0) {
            enterRequested = true;
            scheduleEnter();
        }
    }

    /** Retries until the scene and the canvas are both ready, then animates in. */
    private void scheduleEnter() {
        if (entered || session.released) {
            return;
        }
        canvas.postOnAnimation(() -> {
            if (entered || session.released) {
                return;
            }
            if (!enter()) {
                scheduleEnter();
            }
        });
    }

    RectF previewCanvasGui() {
        return canvasGui.width() > 0 && canvasGui.height() > 0 ? canvasGui : null;
    }

    RectF exitTargetRect() {
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        if (!entered || current == null || current.hudRect() == null) {
            return null;
        }
        ClientConfig config = ClientConfig.getInstance();
        float scale = current.document().scale();
        float naturalWidth = current.hudRect().width() / (scale * session.appliedMultiplier);
        float naturalHeight = current.hudRect().height() / (scale * session.appliedMultiplier);
        return HudRootPlacement.computeGuiRect(
                guiWidth(), guiHeight(),
                HorizontalAlign.valueOf(config.getHudHorizontalPosition()),
                VerticalAlign.valueOf(config.getHudVerticalPosition()),
                config.getHudOffsetX(), config.getHudOffsetY(),
                Math.round(naturalWidth * scale), Math.round(naturalHeight * scale));
    }

    void exit(Runnable end) {
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        if (!entered || current == null || current.hudRect() == null) {
            end.run();
            return;
        }
        RectF target = exitTargetRect();
        if (target != null) {
            animate(session.appliedMultiplier, 1f,
                    current.hudRect().left, current.hudRect().top,
                    target.left, target.top,
                    end);
        }
    }

    private boolean enter() {
        if (session.released) {
            return true;
        }
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        if (current == null || current.hudRect() == null || previewCanvasGui() == null) {
            return false;
        }
        HudScene.DesignSize design = scene.editorDesignSize();
        if (design.width() <= 0 || design.height() <= 0) {
            return false;
        }
        entered = true;
        float fit = fitMultiplier(design.width(), design.height());
        float targetWidth = design.width() * fit;
        float targetHeight = design.height() * fit;
        float targetLeft = canvasGui.left + (canvasGui.width() - targetWidth) / 2f;
        float targetTop = canvasGui.top + (canvasGui.height() - targetHeight) / 2f;
        animate(1f, fit, current.hudRect().left, current.hudRect().top, targetLeft, targetTop,
                null);
        return true;
    }

    private void animate(float fromMultiplier, float toMultiplier,
                         float fromLeft, float fromTop, float toLeft, float toTop,
                         Runnable end) {
        stopZoomAnimation();
        stopTransitionAnimation();
        long now = MuiModApi.getFrameTimeNanos();
        transitionAnimating = true;
        transitionTargetMultiplier = toMultiplier;
        transitionTargetLeft = toLeft;
        transitionTargetTop = toTop;
        transitionEnd = end;
        transitionScale.set(fromMultiplier, 0f, toMultiplier, now);
        transitionLeft.set(fromLeft, 0f, toLeft, now);
        transitionTop.set(fromTop, 0f, toTop, now);
        applyTransitionView(fromMultiplier, fromLeft, fromTop);
        Choreographer.getInstance().postFrameCallback(transitionFrame);
    }

    private void advanceTransition(Choreographer choreographer, long frameTimeNanos) {
        if (!transitionAnimating) {
            return;
        }
        transitionScale.update(frameTimeNanos);
        transitionLeft.update(frameTimeNanos);
        transitionTop.update(frameTimeNanos);
        boolean settled = transitionScale.isSettled(ZOOM_SCALE_EPSILON, ZOOM_SCALE_VELOCITY_EPSILON)
                && transitionLeft.isSettled(ZOOM_POSITION_EPSILON, ZOOM_POSITION_VELOCITY_EPSILON)
                && transitionTop.isSettled(ZOOM_POSITION_EPSILON, ZOOM_POSITION_VELOCITY_EPSILON);
        if (settled) {
            transitionAnimating = false;
            transitionScale.jumpTo(transitionTargetMultiplier);
            transitionLeft.jumpTo(transitionTargetLeft);
            transitionTop.jumpTo(transitionTargetTop);
            applyTransitionView(transitionTargetMultiplier, transitionTargetLeft, transitionTargetTop);
            Runnable end = transitionEnd;
            transitionEnd = null;
            if (end != null) {
                end.run();
            }
        } else {
            applyTransitionView(transitionScale.getValue(), transitionLeft.getValue(), transitionTop.getValue());
            choreographer.postFrameCallback(transitionFrame);
        }
    }

    private void applyTransitionView(float multiplier, float left, float top) {
        session.appliedMultiplier = multiplier;
        viewLeft = left;
        viewTop = top;
        scene.setPreviewView(multiplier, left, top);
        scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", multiplier));
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        session.snapshot = current;
        canvas.setSnapshot(current);
    }

    private void stopTransitionAnimation() {
        if (!transitionAnimating) {
            return;
        }
        transitionAnimating = false;
        transitionEnd = null;
        Choreographer.getInstance().removeFrameCallback(transitionFrame);
    }

    /** Fit scale that keeps the whole HUD inside both canvas axes, using at most {@link #FIT_FILL}. */
    private float fitMultiplier(float naturalWidth, float naturalHeight) {
        float width = Math.max(1f, canvasGui.width() * FIT_FILL - 2f * FIT_PADDING_GUI);
        float height = Math.max(1f, canvasGui.height() * FIT_FILL - 2f * FIT_PADDING_GUI);
        return Math.clamp(Math.min(width / Math.max(1e-3f, naturalWidth),
                height / Math.max(1e-3f, naturalHeight)), MIN_VIEW_SCALE, MAX_VIEW_SCALE);
    }

    void zoomByButton(float factor) {
        if (transitionAnimating) {
            return;
        }
        zoomBy(factor,
                canvasGui.left + canvasGui.width() / 2f,
                canvasGui.top + canvasGui.height() / 2f);
    }

    /** {@code notches} follows the wheel sign; one notch is a 1.25x step. */
    void zoomAt(float notches, float anchorXGui, float anchorYGui) {
        if (transitionAnimating || notches == 0f || !Float.isFinite(notches)) {
            return;
        }
        zoomBy((float) Math.pow(1.25, notches), anchorXGui, anchorYGui);
    }

    private void zoomBy(float factor, float anchorX, float anchorY) {
        if (!Float.isFinite(factor) || factor <= 0f || !Float.isFinite(viewLeft) || !Float.isFinite(viewTop)) {
            return;
        }
        float baseMultiplier = zoomAnimating ? zoomTargetMultiplier : session.appliedMultiplier;
        float target = Math.clamp(baseMultiplier * factor, MIN_VIEW_SCALE, MAX_VIEW_SCALE);
        if (Math.abs(target - baseMultiplier) < 1e-4f) {
            return;
        }
        float baseLeft = zoomAnimating ? zoomTargetLeft : viewLeft;
        float baseTop = zoomAnimating ? zoomTargetTop : viewTop;
        float ratio = target / baseMultiplier;
        float left = clampViewLeftAt(anchorX - (anchorX - baseLeft) * ratio, target);
        float top = clampViewTopAt(anchorY - (anchorY - baseTop) * ratio, target);
        zoomTargetMultiplier = target;
        zoomTargetLeft = left;
        zoomTargetTop = top;
        long now = MuiModApi.getFrameTimeNanos();
        if (!zoomAnimating) {
            zoomAnimating = true;
            zoomScale.set(session.appliedMultiplier, 0f, target, now);
            zoomLeft.set(viewLeft, 0f, left, now);
            zoomTop.set(viewTop, 0f, top, now);
            Choreographer.getInstance().postFrameCallback(zoomFrame);
        } else {
            zoomScale.setTarget(target, now);
            zoomLeft.setTarget(left, now);
            zoomTop.setTarget(top, now);
        }
    }

    private void advanceZoom(Choreographer choreographer, long frameTimeNanos) {
        if (!zoomAnimating) {
            return;
        }
        if (session.released || transitionAnimating) {
            stopZoomAnimation();
            return;
        }
        zoomScale.update(frameTimeNanos);
        zoomLeft.update(frameTimeNanos);
        zoomTop.update(frameTimeNanos);
        boolean settled = zoomScale.isSettled(ZOOM_SCALE_EPSILON, ZOOM_SCALE_VELOCITY_EPSILON)
                && zoomLeft.isSettled(ZOOM_POSITION_EPSILON, ZOOM_POSITION_VELOCITY_EPSILON)
                && zoomTop.isSettled(ZOOM_POSITION_EPSILON, ZOOM_POSITION_VELOCITY_EPSILON);
        if (settled) {
            zoomAnimating = false;
            zoomScale.jumpTo(zoomTargetMultiplier);
            zoomLeft.jumpTo(zoomTargetLeft);
            zoomTop.jumpTo(zoomTargetTop);
            applyPreviewView(zoomTargetMultiplier, zoomTargetLeft, zoomTargetTop);
        } else {
            applyPreviewView(
                    Math.clamp(zoomScale.getValue(), MIN_VIEW_SCALE, MAX_VIEW_SCALE),
                    zoomLeft.getValue(), zoomTop.getValue());
            choreographer.postFrameCallback(zoomFrame);
        }
    }

    private void applyPreviewView(float multiplier, float rawLeft, float rawTop) {
        session.appliedMultiplier = multiplier;
        scene.setPreviewView(multiplier, rawLeft, rawTop);
        session.snapshot = scene.editorSnapshot();
        float left = clampViewLeft(rawLeft);
        float top = clampViewTop(rawTop);
        viewLeft = left;
        viewTop = top;
        if (left != rawLeft || top != rawTop) {
            scene.setPreviewPlacement(left, top);
            session.snapshot = scene.editorSnapshot();
        }
        updateScaleLabel();
        if (session.snapshot != null) {
            canvas.setSnapshot(session.snapshot);
        }
    }

    private void stopZoomAnimation() {
        if (!zoomAnimating) {
            return;
        }
        zoomAnimating = false;
        Choreographer.getInstance().removeFrameCallback(zoomFrame);
    }

    private void shiftZoomTargets(float dxGui, float dyGui) {
        if (!zoomAnimating || (dxGui == 0f && dyGui == 0f)) {
            return;
        }
        zoomLeft.translate(dxGui);
        zoomTop.translate(dyGui);
        zoomTargetLeft += dxGui;
        zoomTargetTop += dyGui;
        clampZoomTargets();
    }

    private void clampZoomTargets() {
        if (!zoomAnimating) {
            return;
        }
        long now = MuiModApi.getFrameTimeNanos();
        float left = clampViewLeftAt(zoomTargetLeft, zoomTargetMultiplier);
        float top = clampViewTopAt(zoomTargetTop, zoomTargetMultiplier);
        if (left != zoomTargetLeft) {
            zoomTargetLeft = left;
            zoomLeft.setTarget(left, now);
        }
        if (top != zoomTargetTop) {
            zoomTargetTop = top;
            zoomTop.setTarget(top, now);
        }
    }

    void panBy(float dxGui, float dyGui) {
        if (transitionAnimating || !Float.isFinite(viewLeft) || !Float.isFinite(viewTop)) {
            return;
        }
        float left = clampViewLeft(viewLeft + dxGui);
        float top = clampViewTop(viewTop + dyGui);
        if (left == viewLeft && top == viewTop) {
            return;
        }
        float appliedDx = left - viewLeft;
        float appliedDy = top - viewTop;
        viewLeft = left;
        viewTop = top;
        scene.setPreviewPlacement(left, top);
        shiftZoomTargets(appliedDx, appliedDy);
    }

    private float currentHudWidth() {
        return session.snapshot == null || session.snapshot.hudRect() == null
                ? 0f : session.snapshot.hudRect().width();
    }

    private float currentHudHeight() {
        return session.snapshot == null || session.snapshot.hudRect() == null
                ? 0f : session.snapshot.hudRect().height();
    }

    private float scaledHudWidth(float multiplier) {
        float width = currentHudWidth();
        float current = session.appliedMultiplier;
        return width > 0f && current > 0f && multiplier > 0f ? width * multiplier / current : width;
    }

    private float scaledHudHeight(float multiplier) {
        float height = currentHudHeight();
        float current = session.appliedMultiplier;
        return height > 0f && current > 0f && multiplier > 0f ? height * multiplier / current : height;
    }

    private float clampViewLeftAt(float value, float multiplier) {
        return clampViewLeft(value, scaledHudWidth(multiplier));
    }

    private float clampViewTopAt(float value, float multiplier) {
        return clampViewTop(value, scaledHudHeight(multiplier));
    }

    private float clampViewLeft(float value) {
        return clampViewLeft(value, currentHudWidth());
    }

    private float clampViewLeft(float value, float hudWidth) {
        float min = canvasGui.left - hudWidth + PAN_KEEP_VISIBLE_GUI;
        float max = canvasGui.right - PAN_KEEP_VISIBLE_GUI;
        if (min > max) {
            return (canvasGui.left + canvasGui.right - hudWidth) / 2f;
        }
        return Math.clamp(value, min, max);
    }

    private float clampViewTop(float value) {
        return clampViewTop(value, currentHudHeight());
    }

    private float clampViewTop(float value, float hudHeight) {
        float min = canvasGui.top - hudHeight + PAN_KEEP_VISIBLE_GUI;
        float max = canvasGui.bottom - PAN_KEEP_VISIBLE_GUI;
        if (min > max) {
            return (canvasGui.top + canvasGui.bottom - hudHeight) / 2f;
        }
        return Math.clamp(value, min, max);
    }

    private void updateScaleLabel() {
        scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", session.appliedMultiplier));
    }

    void release() {
        stopZoomAnimation();
        stopTransitionAnimation();
        scene.setPreviewScale(1f);
        scene.clearPreviewPlacement();
    }

    private static float guiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 1f;
        }
        return (float) minecraft.getWindow().getGuiScale();
    }

    private static int guiWidth() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledWidth();
    }

    private static int guiHeight() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledHeight();
    }
}
