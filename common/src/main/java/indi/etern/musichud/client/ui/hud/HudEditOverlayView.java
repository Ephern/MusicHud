package indi.etern.musichud.client.ui.hud;

import icyllis.modernui.R;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.Color;
import icyllis.modernui.graphics.Paint;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.util.FloatProperty;
import icyllis.modernui.util.IntProperty;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.hud.editor.PresetBrowser;
import indi.etern.musichud.client.ui.hud.layout.Corners;
import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.HudRootPlacement;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.utils.ui.SpringInterpolator;
import indi.etern.musichud.interfaces.ClientConfig;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

public class HudEditOverlayView extends View {
    private static final int OFFSET_LIMIT = 1920;
    private static final int MIN_HEIGHT = 16;
    private static final int MAX_HEIGHT = 256;
    private static final int MAX_WIDTH = 800;
    private static final int HIT_DP = 8;
    private static final int HANDLE_VISUAL_DP = 8;
    private static final int EDGE_MARKER_LENGTH_DP = 24;
    private static final int EDGE_MARKER_THICKNESS_DP = 3;
    private static final int BORDER_THICKNESS_DP = 1;
    private static final float HANDLE_HOVER_SCALE = 1.25f;
    private static final float HANDLE_PRESSED_SCALE = 0.8f;
    private static final int HANDLE_ANIM_DURATION = 200;
    private static final long CONFIG_SAVE_DEBOUNCE_MS = 300;
    private static final SpringInterpolator HANDLE_SCALE_INTERPOLATOR =
            new SpringInterpolator(HANDLE_ANIM_DURATION / 1000f, 0.9f, 0f, HANDLE_ANIM_DURATION / 1000f);

    private static final int[] PRESSED_STATE = {R.attr.state_pressed};
    private static final int[] HOVERED_STATE = {R.attr.state_hovered};
    private static final int[] EMPTY_STATE = {};

    private static final Handle[] VISIBLE_HANDLES = {
            Handle.TOP_LEFT, Handle.TOP_RIGHT, Handle.BOTTOM_LEFT, Handle.BOTTOM_RIGHT,
            Handle.TOP, Handle.BOTTOM, Handle.LEFT, Handle.RIGHT
    };

    private static final IntProperty<HandleVisual> COLOR_PROPERTY =
            new IntProperty<>("handleColor") {
                @Override
                public void setValue(HandleVisual target, int value) {
                    target.color = value;
                }

                @Override
                public Integer get(HandleVisual target) {
                    return target.color;
                }
            };

    private static final FloatProperty<HandleVisual> SCALE_PROPERTY =
            new FloatProperty<>("handleScale") {
                @Override
                public void setValue(HandleVisual target, float value) {
                    target.scale = value;
                }

                @Override
                public Float get(HandleVisual target) {
                    return target.scale;
                }
            };

    private final ClientConfig clientConfig = ClientConfig.getInstance();
    private final HudScene hudScene = HudScene.getInstance();
    private final Paint borderPaint = new Paint();
    private final Paint handlePaint = new Paint();
    private final Map<Handle, HandleVisual> handleVisuals = new EnumMap<>(Handle.class);

    private Handle hoveredHandle = Handle.NONE;
    private Handle activeHandle = Handle.NONE;
    private float dragStartPointerX;
    private float dragStartPointerY;
    private RectF dragStartRect;
    private float dragStartScale = 1f;
    @Setter
    private Runnable onConfigChanged;
    @Setter
    private PresetBrowser presets;
    private PresetDraft resizeStart;
    private boolean configSavePending;
    private final Runnable configSaveTask = () -> {
        if (!configSavePending) {
            return;
        }
        configSavePending = false;
        clientConfig.save();
    };

    private final Supplier<HudScene.RenderedRoot> capturedRoot;
    private HudScene.RenderedRoot displayedRoot;

    public HudEditOverlayView(Context context, Supplier<HudScene.RenderedRoot> capturedRoot) {
        super(context);
        this.capturedRoot = capturedRoot;
        setClickable(true);
        setFocusable(false);
        int defaultColor = Color.toArgb(Theme.HUD_HANDLE_STATES.getDefaultColor());
        for (Handle handle : VISIBLE_HANDLES) {
            HandleVisual visual = new HandleVisual();
            visual.color = defaultColor;
            handleVisuals.put(handle, visual);
        }
    }

    public void refresh() {
        invalidate();
        // Guarantees a traversal even if the immediate invalidate was swallowed by a pending one.
        postInvalidateOnAnimation();
    }

    public RectF getHudGuiRect() {
        return currentGuiRect();
    }

    private RectF currentGuiRect() {
        RectF actual = hudScene.hudGuiRect();
        if (actual != null) {
            return actual;
        }
        return HudRootPlacement.computeGuiRect(scaledWidth(), scaledHeight(),
                HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()),
                clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY(),
                clientConfig.getHudWidth(), clientConfig.getHudHeight());
    }

    private RectF displayedGuiRect() {
        var frame = displayedRoot;
        return frame == null ? currentGuiRect() : new RectF(frame.x(), frame.y(),
                frame.x() + frame.width(), frame.y() + frame.height());
    }

    private RectF hudRectPhysical() {
        RectF gui = displayedGuiRect();
        float scale = guiScale();
        return new RectF(gui.left * scale, gui.top * scale, gui.right * scale, gui.bottom * scale);
    }

    private static int scaledWidth() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int scaledHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private static float guiScale() {
        return (float) Minecraft.getInstance().getWindow().getGuiScale();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                dragStartPointerX = ev.getX();
                dragStartPointerY = ev.getY();
                activeHandle = hitTest(ev.getX(), ev.getY());
                // Shift keeps uniform scaling available even on fixed-size layouts.
                resizeStart = null;
                if (presets != null && activeHandle != Handle.NONE && activeHandle != Handle.MOVE) {
                    var start = presets.beginRootResize();
                    if (!ev.isShiftPressed() && start != null && resizesFixedAxis(start, activeHandle)) {
                        resizeStart = start;
                    }
                }
                dragStartRect = displayedGuiRect();
                dragStartScale = hudScene.layoutScale();
                refreshHandleVisuals();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (activeHandle != Handle.NONE && dragStartRect != null) {
                    float scale = guiScale();
                    float dx = (ev.getX() - dragStartPointerX) / scale;
                    float dy = (ev.getY() - dragStartPointerY) / scale;
                    applyDrag(dragStartRect, activeHandle, dx, dy);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeHandle != Handle.NONE) {
                    activeHandle = Handle.NONE;
                    dragStartRect = null;
                    resizeStart = null;
                    flushConfigSave();
                    refreshHandleVisuals();
                    invalidate();
                }
                return true;
            }
            default -> {
                return super.onTouchEvent(ev);
            }
        }
    }

    @Override
    public boolean onHoverEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                Handle h = activeHandle != Handle.NONE ? activeHandle : hitTest(ev.getX(), ev.getY());
                if (h != hoveredHandle) {
                    hoveredHandle = h;
                    refreshHandleVisuals();
                    invalidate();
                }
            }
            case MotionEvent.ACTION_HOVER_EXIT -> {
                if (hoveredHandle != Handle.NONE) {
                    hoveredHandle = Handle.NONE;
                    refreshHandleVisuals();
                    invalidate();
                }
            }
            default -> {
            }
        }
        return super.onHoverEvent(ev);
    }

    private Handle hitTest(float x, float y) {
        RectF r = hudRectPhysical();
        if (r.width() <= 0 || r.height() <= 0) {
            return Handle.NONE;
        }
        int hit = dp(HIT_DP);
        float left = r.left;
        float right = r.right;
        float top = r.top;
        float bottom = r.bottom;
        boolean xNearLeft = Math.abs(x - left) <= hit;
        boolean xNearRight = Math.abs(x - right) <= hit;
        boolean yNearTop = Math.abs(y - top) <= hit;
        boolean yNearBottom = Math.abs(y - bottom) <= hit;
        if (xNearLeft && yNearTop) return Handle.TOP_LEFT;
        if (xNearRight && yNearTop) return Handle.TOP_RIGHT;
        if (xNearLeft && yNearBottom) return Handle.BOTTOM_LEFT;
        if (xNearRight && yNearBottom) return Handle.BOTTOM_RIGHT;
        if (yNearTop && x >= left - hit && x <= right + hit) return Handle.TOP;
        if (yNearBottom && x >= left - hit && x <= right + hit) return Handle.BOTTOM;
        if (xNearLeft && y >= top - hit && y <= bottom + hit) return Handle.LEFT;
        if (xNearRight && y >= top - hit && y <= bottom + hit) return Handle.RIGHT;
        if (x >= left && x <= right && y >= top && y <= bottom) return Handle.MOVE;
        return Handle.NONE;
    }

    private static boolean resizesFixedAxis(PresetDraft start, Handle handle) {
        var style = start.document().root().style();
        return switch (handle) {
            case LEFT, RIGHT -> style.width().isFixed();
            case TOP, BOTTOM -> style.height().isFixed();
            case TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT -> start.hasFixedRootAxis();
            default -> false;
        };
    }

    private void applyDrag(RectF startRect, Handle handle, float dx, float dy) {
        if (handle == Handle.NONE) {
            return;
        }
        HorizontalAlign ha = HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition());
        VerticalAlign va = VerticalAlign.valueOf(clientConfig.getHudVerticalPosition());

        if (handle == Handle.MOVE) {
            RectF rect = new RectF(startRect);
            rect.offset(dx, dy);
            HudRootPlacement.Values values = HudRootPlacement.reverseGuiRect(scaledWidth(), scaledHeight(), ha, va,
                    rect.left, rect.top, rect.right, rect.bottom);
            int newOffsetX = Math.clamp(values.offsetX(), -OFFSET_LIMIT, OFFSET_LIMIT);
            int newOffsetY = Math.clamp(values.offsetY(), -OFFSET_LIMIT, OFFSET_LIMIT);
            boolean changed = false;
            if (newOffsetX != clientConfig.getHudOffsetX()) {
                clientConfig.setHudOffsetX(newOffsetX);
                changed = true;
            }
            if (newOffsetY != clientConfig.getHudOffsetY()) {
                clientConfig.setHudOffsetY(newOffsetY);
                changed = true;
            }
            if (!changed) {
                return;
            }
            scheduleConfigSave();
            hudScene.updateLayoutFromConfig();
        } else {
            float width, height;
            if (resizeStart != null) {
                float dw = switch (handle) {
                    case LEFT, TOP_LEFT, BOTTOM_LEFT -> -dx;
                    case RIGHT, TOP_RIGHT, BOTTOM_RIGHT -> dx;
                    default -> 0;
                };
                float dh = switch (handle) {
                    case TOP, TOP_LEFT, TOP_RIGHT -> -dy;
                    case BOTTOM, BOTTOM_LEFT, BOTTOM_RIGHT -> dy;
                    default -> 0;
                };
                var next = resizeStart.resizeRoot(dw, dh);
                if (!presets.resizeRoot(next)) return;
                var style = next.document().root().style();
                width = style.width().isFixed() ? style.width().value().toPx(dragStartScale) : startRect.width();
                height = style.height().isFixed() ? style.height().value().toPx(dragStartScale) : startRect.height();
            } else {
                // Scale is uniform, so the drag ratio is absolute against the drag-start scale. Applying
                // it as a factor to the live scale would compound every move.
                float ratio = dragRatio(startRect, handle, dx, dy);
                float targetScale = Math.clamp(dragStartScale * ratio, 0.25f, 8f);
                float appliedRatio = targetScale / Math.max(1e-4f, dragStartScale);
                width = startRect.width() * appliedRatio;
                height = startRect.height() * appliedRatio;
                if (presets == null) hudScene.setLayoutScale(targetScale);
                else presets.resize(targetScale);
            }
            float left = pinnedLeft(startRect, handle, width);
            float top = pinnedTop(startRect, handle, height);
            HudRootPlacement.Values values = HudRootPlacement.reverseGuiRect(scaledWidth(), scaledHeight(), ha, va,
                    left, top, left + width, top + height);
            clientConfig.setHudOffsetX(Math.clamp(values.offsetX(), -OFFSET_LIMIT, OFFSET_LIMIT));
            clientConfig.setHudOffsetY(Math.clamp(values.offsetY(), -OFFSET_LIMIT, OFFSET_LIMIT));
            scheduleConfigSave();
            hudScene.updateLayoutFromConfig();
        }
        if (onConfigChanged != null) {
            onConfigChanged.run();
        }
    }

    /** Uniform scale ratio implied by the dragged edge, relative to the drag start. */
    private static float dragRatio(RectF start, Handle handle, float dx, float dy) {
        boolean horizontal = switch (handle) {
            case LEFT, RIGHT -> true;
            case TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT -> Math.abs(dx) > Math.abs(dy);
            default -> false;
        };
        if (horizontal) {
            if (start.width() <= 1f) {
                return 1f;
            }
            float newWidth = switch (handle) {
                case LEFT, TOP_LEFT, BOTTOM_LEFT -> start.width() - dx;
                case RIGHT, TOP_RIGHT, BOTTOM_RIGHT -> start.width() + dx;
                default -> start.width();
            };
            return Math.clamp(newWidth, 4f, MAX_WIDTH) / start.width();
        }
        if (start.height() <= 1f) {
            return 1f;
        }
        float newHeight = switch (handle) {
            case TOP, TOP_LEFT, TOP_RIGHT -> start.height() - dy;
            case BOTTOM, BOTTOM_LEFT, BOTTOM_RIGHT -> start.height() + dy;
            default -> start.height();
        };
        return clampStep(newHeight, 2, MIN_HEIGHT, MAX_HEIGHT) / start.height();
    }

    private static float pinnedLeft(RectF start, Handle handle, float width) {
        return switch (handle) {
            case LEFT, TOP_LEFT, BOTTOM_LEFT -> start.right - width;
            case TOP, BOTTOM -> start.left + (start.width() - width) / 2f;
            default -> start.left;
        };
    }

    private static float pinnedTop(RectF start, Handle handle, float height) {
        return switch (handle) {
            case TOP, TOP_LEFT, TOP_RIGHT -> start.bottom - height;
            case LEFT, RIGHT -> start.top + (start.height() - height) / 2f;
            default -> start.top;
        };
    }

    private void scheduleConfigSave() {
        configSavePending = true;
        removeCallbacks(configSaveTask);
        postDelayed(configSaveTask, CONFIG_SAVE_DEBOUNCE_MS);
    }

    private void flushConfigSave() {
        removeCallbacks(configSaveTask);
        if (!configSavePending) {
            return;
        }
        configSavePending = false;
        clientConfig.save();
    }

    @Override
    protected void onDetachedFromWindow() {
        flushConfigSave();
        super.onDetachedFromWindow();
    }

    private static int clampStep(float value, int step, int min, int max) {
        int stepped = Math.round(value / step) * step;
        return Math.clamp(stepped, min, max);
    }

    @Override
    protected void onDraw(@NotNull Canvas canvas) {
        super.onDraw(canvas);
        // The UI can process several pointer events before the next Minecraft background arrives.
        displayedRoot = capturedRoot.get();
        RectF r = hudRectPhysical();
        if (r.width() <= 0 || r.height() <= 0) {
            return;
        }
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(BORDER_THICKNESS_DP));
        borderPaint.setColor(Theme.HUD_EDIT_BORDER_COLOR);
        float scale = guiScale();
        Corners corners = displayedRoot == null ? hudScene.rootCorners() : displayedRoot.corners();
        canvas.drawRoundRect(r, corners.topLeft() * scale, corners.topRight() * scale,
                corners.bottomRight() * scale, corners.bottomLeft() * scale, borderPaint);

        drawHandleMarker(canvas, Handle.TOP_LEFT, r.left, r.top);
        drawHandleMarker(canvas, Handle.TOP_RIGHT, r.right, r.top);
        drawHandleMarker(canvas, Handle.BOTTOM_LEFT, r.left, r.bottom);
        drawHandleMarker(canvas, Handle.BOTTOM_RIGHT, r.right, r.bottom);
        drawHandleMarker(canvas, Handle.TOP, (r.left + r.right) / 2, r.top);
        drawHandleMarker(canvas, Handle.BOTTOM, (r.left + r.right) / 2, r.bottom);
        drawHandleMarker(canvas, Handle.LEFT, r.left, (r.top + r.bottom) / 2);
        drawHandleMarker(canvas, Handle.RIGHT, r.right, (r.top + r.bottom) / 2);
    }

    private void refreshHandleVisuals() {
        for (Handle handle : VISIBLE_HANDLES) {
            updateHandleVisual(handle);
        }
    }

    private void updateHandleVisual(Handle handle) {
        HandleVisual visual = handleVisuals.get(handle);
        if (visual == null) {
            return;
        }
        int[] state = handleState(handle);
        if (visual.state == state) {
            return;
        }
        visual.state = state;

        int targetColor = Color.toArgb(Theme.HUD_HANDLE_STATES.getColorForState(
                state, Theme.HUD_HANDLE_STATES.getDefaultColor()));
        float targetScale = state == PRESSED_STATE
                ? HANDLE_PRESSED_SCALE
                : state == HOVERED_STATE ? HANDLE_HOVER_SCALE : 1f;

        if (visual.animator != null) {
            visual.animator.cancel();
            visual.animator = null;
        }

        ObjectAnimator colorAnimator = ObjectAnimator.ofArgb(visual, COLOR_PROPERTY,
                visual.color, targetColor);
        colorAnimator.setDuration(HANDLE_ANIM_DURATION);
        colorAnimator.setInterpolator(Easing.EASE_OUT_QUAD);
        colorAnimator.addUpdateListener(animation -> invalidate());

        ObjectAnimator scaleAnimator = ObjectAnimator.ofFloat(visual, SCALE_PROPERTY,
                visual.scale, targetScale);
        scaleAnimator.setDuration(HANDLE_ANIM_DURATION);
        scaleAnimator.setInterpolator(HANDLE_SCALE_INTERPOLATOR);

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(colorAnimator, scaleAnimator);
        visual.animator = animatorSet;
        animatorSet.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (visual.animator == animatorSet) {
                    visual.animator = null;
                }
            }
        });
        animatorSet.start();
    }

    private void drawHandleMarker(Canvas canvas, Handle handle, float cx, float cy) {
        HandleVisual visual = handleVisuals.get(handle);
        if (visual == null) {
            return;
        }
        handlePaint.setColor(visual.color);
        float scale = visual.scale;
        switch (handle) {
            case TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT -> {
                float half = dp(HANDLE_VISUAL_DP) * scale / 2f;
                handlePaint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, half, handlePaint);
            }
            case TOP, BOTTOM -> {
                float length = dp(EDGE_MARKER_LENGTH_DP) * scale;
                handlePaint.setStyle(Paint.Style.STROKE);
                handlePaint.setStrokeWidth(dp(EDGE_MARKER_THICKNESS_DP));
                handlePaint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(cx - length / 2, cy, cx + length / 2, cy, handlePaint);
            }
            case LEFT, RIGHT -> {
                float length = dp(EDGE_MARKER_LENGTH_DP) * scale;
                handlePaint.setStyle(Paint.Style.STROKE);
                handlePaint.setStrokeWidth(dp(EDGE_MARKER_THICKNESS_DP));
                handlePaint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(cx, cy - length / 2, cx, cy + length / 2, handlePaint);
            }
            default -> {
            }
        }
    }

    private int[] handleState(Handle handle) {
        if (activeHandle == handle) {
            return PRESSED_STATE;
        }
        if (hoveredHandle == handle) {
            return HOVERED_STATE;
        }
        return EMPTY_STATE;
    }

    private static final class HandleVisual {
        int color;
        float scale = 1f;
        int[] state = EMPTY_STATE;
        AnimatorSet animator;
    }

    private enum Handle {
        NONE, MOVE, LEFT, RIGHT, TOP, BOTTOM, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    }
}
