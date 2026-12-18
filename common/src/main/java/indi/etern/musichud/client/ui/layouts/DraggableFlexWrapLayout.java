package indi.etern.musichud.client.ui.layouts;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.ValueAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;

/** Opt-in sorting for a flow of clickable children. Nested buttons keep their own touch targets. */
public final class DraggableFlexWrapLayout extends FlexWrapLayout {
    public interface OnReorderListener {
        void onReorder(View child, int from, int to);
    }

    // ModernUI 3.13 RenderProperties.computeTransform applies XY translation twice.
    // Keep drag coordinates in rendered pixels, including when interrupting a reflow.
    private static final float TRANSLATION_SCALE = 2f;

    private record Position(View view, float x, float y) {
        Position(View view) {
            this(view, view.getLeft() + view.getTranslationX() * TRANSLATION_SCALE,
                    view.getTop() + view.getTranslationY() * TRANSLATION_SCALE);
        }
    }

    private static void setVisualOffset(View view, float dx, float dy) {
        view.setTranslationX(dx / TRANSLATION_SCALE);
        view.setTranslationY(dy / TRANSLATION_SCALE);
    }

    private OnReorderListener listener;
    private Consumer<Boolean> lockScroll;
    private IntUnaryOperator scroll;
    private boolean animations = true;
    private View pressed;
    private List<View> order;
    private int from;
    private float downX, downY, rawY, startX, startY, dragX, dragY;
    private ValueAnimator shift;
    private final List<Position> positions = new ArrayList<>();
    private boolean settling;
    private final Runnable scrollTick = this::scrollFrame;

    public DraggableFlexWrapLayout(Context context) {
        super(context);
    }

    public void setOnReorderListener(OnReorderListener listener) {
        this.listener = listener;
    }

    public void setScrollHost(Consumer<Boolean> lockScroll, IntUnaryOperator scroll) {
        this.lockScroll = lockScroll;
        this.scroll = scroll;
    }

    @Override
    public void setAnimationsEnabled(boolean enabled) {
        animations = enabled;
        if (order == null && !settling) super.setAnimationsEnabled(enabled);
    }

    /** Reconcile without detaching live children or counting fading children as positions. */
    public void setChildOrder(List<? extends View> children) {
        int last = -1;
        boolean moving = false;
        for (View child : children) {
            int index = indexOfChild(child);
            if (index < 0) throw new IllegalArgumentException("Not a child");
            if (index < last) moving = true;
            if (moving) bringChildToFront(child);
            last = index;
        }
        if (moving) requestLayout();
    }

    /** Attach to the direct child, leaving its click listener and descendant buttons intact. */
    public boolean onChildTouch(View child, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                if (listener == null || child.getParent() != this || !child.isEnabled()) return false;
                pressed = child;
                downX = event.getRawX();
                downY = event.getRawY();
                child.setPressed(true);
                if (lockScroll != null) lockScroll.accept(true);
                requestDisallowInterceptTouchEvent(true);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (child != pressed) return false;
                rawY = event.getRawY();
                float dx = event.getRawX() - downX;
                float dy = rawY - downY;
                if (order == null) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) < dp(4)) return true;
                    begin(child);
                }
                dragX = startX + dx;
                dragY = startY + dy;
                move();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (child != pressed) return false;
                finish(event.getActionMasked() == MotionEvent.ACTION_UP);
            }
            default -> { return false; }
        }
        return true;
    }

    private void begin(View child) {
        stopShift();
        Position start = new Position(child);
        startX = start.x;
        startY = start.y;
        // Finish any disappearing ghosts. While dragging we animate translations ourselves,
        // leaving the base layout's measured frames available for stable hit testing.
        super.setAnimationsEnabled(false);
        settling = false;
        order = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            View item = getChildAt(i);
            if (item.getVisibility() == VISIBLE) order.add(item);
        }
        from = order.indexOf(child);
        child.setTranslationZ(dp(4));
        child.setPressed(false);
        if (scroll != null) postOnAnimation(scrollTick);
    }

    private void scrollFrame() {
        if (order == null) return;
        int delta = scroll.applyAsInt(Math.round(rawY));
        if (delta != 0) {
            startY += delta;
            dragY += delta;
            move();
        }
        postOnAnimation(scrollTick);
    }

    private void move() {
        followPointer();
        float x = dragX + pressed.getWidth() / 2f;
        float y = dragY + pressed.getHeight() / 2f;
        // Use the nearest row in the gutter instead of jumping to its start/end.
        View nearest = pressed;
        float distance = Float.MAX_VALUE;
        for (View item : order) {
            float gap = Math.max(item.getTop() - y, y - item.getBottom());
            if (gap < distance) {
                distance = gap;
                nearest = item;
            }
        }
        if (distance >= 0 && y >= order.getFirst().getTop() && y < order.getLast().getBottom()) {
            y = nearest.getTop() + nearest.getHeight() / 2f;
        }
        int current = order.indexOf(pressed);
        int target = 0;
        for (View item : order) {
            if (item == pressed) continue;
            if (y < item.getTop()) break;
            if (y < item.getBottom() && x < item.getLeft() + item.getWidth() / 2f) break;
            target++;
        }
        if (target == current) return;
        order.remove(current);
        order.add(target, pressed);
        setChildOrder(order);
    }

    private void followPointer() {
        setVisualOffset(pressed, dragX - pressed.getLeft(), dragY - pressed.getTop());
        pressed.setAlpha(0.9f);
    }

    public void cancelDrag() {
        if (pressed != null) finish(false);
    }

    private void finish(boolean commit) {
        View child = pressed;
        pressed = null;
        child.setPressed(false);
        requestDisallowInterceptTouchEvent(false);
        if (lockScroll != null) lockScroll.accept(false);
        if (order == null) {
            if (commit) child.performClick();
            return;
        }
        removeCallbacks(scrollTick);
        int to = order.indexOf(child);
        if (!commit) {
            order.remove(to);
            order.add(from, child);
            setChildOrder(order);
        }
        order = null;
        child.setTranslationZ(0f);
        child.setAlpha(1f);
        settling = true;
        requestLayout();
        if (commit && from != to) listener.onReorder(child, from, to);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (order == null && !settling) {
            super.onLayout(changed, left, top, right, bottom);
            return;
        }
        stopShift();
        positions.clear();
        for (int i = 0; i < getChildCount(); i++) {
            View item = getChildAt(i);
            if (item != pressed) positions.add(new Position(item));
        }
        super.onLayout(changed, left, top, right, bottom);
        if (settling) {
            settling = false;
            super.setAnimationsEnabled(animations);
        } else {
            followPointer();
        }
        if (!animations) return;
        positions.removeIf(p -> p.x == p.view.getLeft() && p.y == p.view.getTop());
        if (positions.isEmpty()) return;
        shift = ValueAnimator.ofFloat(0f, 1f);
        shift.setDuration(150);
        shift.addUpdateListener(a -> translate(positions, 1f - a.getAnimatedFraction()));
        shift.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NotNull Animator animation) {
                if (shift == animation) {
                    positions.clear();
                    shift = null;
                }
            }
        });
        translate(positions, 1f);
        shift.start();
    }

    private static void translate(List<Position> positions, float amount) {
        for (Position p : positions) {
            setVisualOffset(p.view, (p.x - p.view.getLeft()) * amount, (p.y - p.view.getTop()) * amount);
        }
    }

    private void stopShift() {
        if (shift != null) shift.cancel();
        shift = null;
    }

    @Override
    public void removeView(@NotNull View child) {
        cancelDrag();
        // A disappearing child now belongs to the base layout's exit animation.
        if (positions.removeIf(p -> p.view == child)) {
            child.setTranslationX(0f);
            child.setTranslationY(0f);
        }
        super.removeView(child);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelDrag();
        stopShift();
        settling = false;
        super.setAnimationsEnabled(animations);
        super.onDetachedFromWindow();
    }
}
