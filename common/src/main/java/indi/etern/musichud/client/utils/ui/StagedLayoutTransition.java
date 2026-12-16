package indi.etern.musichud.client.utils.ui;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.animation.TimeInterpolator;
import icyllis.modernui.util.FloatProperty;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;

/** Fade out, resize/reposition the surviving children, then fade in. Use one instance per group. */
public final class StagedLayoutTransition extends LayoutTransition {
    // Keep the view's own alpha (disabled controls, muted tree rows) independent of the fade.
    private static final FloatProperty<View> FADE = new FloatProperty<>("transitionAlpha") {
        @Override
        public void setValue(View view, float value) {
            view.setTransitionAlpha(value);
        }

        @Override
        public Float get(View view) {
            return view.getTransitionAlpha();
        }
    };

    private boolean changingVisibility;

    /** All durations are in milliseconds. A zero duration skips that phase. */
    public StagedLayoutTransition(long hideMs, long resizeMs, long showMs) {
        if (hideMs < 0 || resizeMs < 0 || showMs < 0) {
            throw new IllegalArgumentException("Transition durations must be non-negative");
        }
        long resizeEnd = Math.addExact(hideMs, resizeMs);
        long showEnd = Math.addExact(resizeEnd, showMs);
        setAnimateParentHierarchy(false);
        enableTransitionType(CHANGING);
        // Read the current alpha on reversal, including a pending fade-in still held at zero.
        setAnimator(DISAPPEARING, ObjectAnimator.ofFloat(null, FADE, 0f));
        setAnimator(APPEARING, ObjectAnimator.ofFloat(null, FADE, 0f, 1f));
        TimeInterpolator spring = criticalSpring();
        // LayoutTransition seeks its ObjectAnimators to time zero before start(), which can
        // bypass startDelay. Hold the initial value in the interpolation itself instead.
        phase(DISAPPEARING, 0, hideMs, Easing.EASE_IN_QUAD);
        phase(CHANGE_DISAPPEARING, hideMs, resizeEnd, spring);
        phase(CHANGE_APPEARING, hideMs, resizeEnd, spring);
        phase(CHANGING, 0, resizeMs, spring);
        phase(APPEARING, resizeEnd, showEnd, Easing.EASE_OUT_QUAD);
    }

    /** Use the same phase for views whose lifetime is managed by a virtual list. */
    public ObjectAnimator fade(View view, boolean appearing) {
        int type = appearing ? APPEARING : DISAPPEARING;
        ObjectAnimator animator = ((ObjectAnimator) getAnimator(type)).clone();
        animator.setTarget(view);
        animator.setDuration(getDuration(type));
        animator.setInterpolator(getInterpolator(type));
        return animator;
    }

    private void phase(int type, long start, long end, TimeInterpolator curve) {
        setStartDelay(type, 0);
        setDuration(type, end);
        setInterpolator(type, progress -> {
            if (progress >= 1f) return 1f;
            float elapsed = progress * end;
            return elapsed <= start ? 0f : curve.getInterpolation((elapsed - start) / (end - start));
        });
    }

    private static TimeInterpolator criticalSpring() {
        // Use normalized time so every bounds animator can sample the same curve independently.
        SpringValue spring = new SpringValue(1f, 1f);
        spring.set(0f, 0f, 1f, 0L);
        float end = spring.update(1_000_000_000L);
        return progress -> spring.update(Math.round(progress * 1_000_000_000d)) / end;
    }

    @Override
    public void addChild(ViewGroup parent, View child) {
        if (parent.isLaidOut()) super.addChild(parent, child);
    }

    @Override
    public void removeChild(ViewGroup parent, View child) {
        if (parent.isLaidOut()) super.removeChild(parent, child);
    }

    @Override
    public void showChild(ViewGroup parent, View child, int oldVisibility) {
        if (!parent.isLaidOut()) return;
        changingVisibility = true;
        try {
            super.showChild(parent, child, oldVisibility);
        } finally {
            changingVisibility = false;
        }
    }

    @Override
    public void hideChild(ViewGroup parent, View child, int newVisibility) {
        if (!parent.isLaidOut()) return;
        changingVisibility = true;
        try {
            super.hideChild(parent, child, newVisibility);
        } finally {
            changingVisibility = false;
        }
    }

    @Override
    public void cancel(int type) {
        // ModernUI ends every opposite fade on each visibility change. A form update can hide
        // and show many rows in one pass. Let it cancel just the reversed child's animator.
        // Real removals still need ViewGroup's cancellation before reattaching the same child.
        if (changingVisibility && (type == APPEARING || type == DISAPPEARING)) return;
        super.cancel(type);
    }
}
