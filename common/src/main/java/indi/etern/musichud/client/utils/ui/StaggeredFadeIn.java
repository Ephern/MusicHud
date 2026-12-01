package indi.etern.musichud.client.utils.ui;

import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.view.View;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Fades views in after an index-based delay so a group of rows appears as a cascade. */
public final class StaggeredFadeIn {
    private static final long DURATION_MS = 400;
    // Log-normalized wave: every row keeps a distinct delay, while short batches stay tight and
    // long batches still finish within a bounded tail.
    private static final float MAX_DELAY_MILLIS = 600;
    private static final double MIN_LOG_NORM = 5;

    private StaggeredFadeIn() {
    }

    /** Animates one item of a batch of {@code count}; {@code index} is local and starts at 0. */
    @NotNull
    public static ObjectAnimator create(@NotNull View view, int index, int count) {
        view.setAlpha(0f);
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.ALPHA, 1f);
        animator.setDuration(DURATION_MS);
        animator.setStartDelay(delayFor(index, count));
        animator.setInterpolator(Easing.EASE_OUT_QUAD);
        return animator;
    }

    public static void playBatch(@NotNull List<? extends View> views) {
        int count = views.size();
        for (int i = 0; i < count; i++) {
            create(views.get(i), i, count).start();
        }
    }

    /** Delay for the row {@code index} positions into a batch of {@code count} rows. */
    public static long delayFor(int index, int count) {
        int row = Math.max(index, 0);
        double norm = Math.max(MIN_LOG_NORM, Math.log(1 + Math.max(count, 1)));
        float fraction = Math.clamp((float) (Math.log(1 + row) / norm), 0f, 1f);
        return Math.round(fraction * MAX_DELAY_MILLIS);
    }
}
