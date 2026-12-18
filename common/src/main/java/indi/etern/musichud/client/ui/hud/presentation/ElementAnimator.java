package indi.etern.musichud.client.ui.hud.presentation;

import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.SpringValue;

/**
 * Alpha-then-size visibility transition plus a natural-size follower: while shown, the size spring
 * chases the measured size so content changes (e.g. a longer lyric block) ease instead of jumping.
 */
final class ElementAnimator {
    enum Phase {
        SHOWN,
        FADING_OUT,
        COLLAPSING,
        HIDDEN,
        EXPANDING,
        FADING_IN
    }

    private static final float FADE_SECONDS = 0.15f;
    private static final float SIZE_RESPONSE = 0.2f;
    private static final float SIZE_TOLERANCE = 0.05f;

    private final SpringValue size = new SpringValue(SIZE_RESPONSE, 1f);
    private Phase phase = Phase.SHOWN;
    private boolean wantsVisible = true;
    private boolean initialized;
    private boolean firstEvaluation = true;
    private float naturalSize;
    private float alpha = 1f;
    private float alphaFrom = 1f;
    private float alphaTo = 1f;
    private long alphaStartNanos;

    boolean wantsVisible() {
        return wantsVisible;
    }

    Phase phase() {
        return phase;
    }

    float alpha() {
        return alpha;
    }

    float size() {
        return size.getValue();
    }

    /**
     * 0..1 share of the natural main size the element currently occupies. During a transition this
     * tracks the size spring, so gap and margins can collapse with the element instead of popping.
     */
    float flowProgress() {
        if (phase == Phase.SHOWN) {
            return 1f;
        }
        float natural = naturalSize;
        if (natural > 1e-4f) {
            return Math.clamp(size.getValue() / natural, 0f, 1f);
        }
        return alpha;
    }

    float naturalSize() {
        return naturalSize;
    }

    boolean hidden() {
        return phase == Phase.HIDDEN;
    }

    boolean animating() {
        return phase != Phase.SHOWN || !size.isSettled(SIZE_TOLERANCE, 1f);
    }

    void setTarget(boolean visible, long nowNanos) {
        if (firstEvaluation) {
            // A freshly built layout starts settled: hidden elements must not fade out from alpha 1
            // after every refreshStyle(), which drags do once per frame.
            firstEvaluation = false;
            wantsVisible = visible;
            if (!visible) {
                phase = Phase.HIDDEN;
                alpha = 0f;
                size.jumpTo(0f);
            }
            return;
        }
        if (visible == wantsVisible) {
            return;
        }
        wantsVisible = visible;
        if (visible) {
            phase = Phase.EXPANDING;
        } else {
            fadeTo(0f, nowNanos);
            phase = Phase.FADING_OUT;
        }
    }

    /** Feeds the measured size of this frame; retargets the spring while the element is shown. */
    void setNatural(float natural, long nowNanos, boolean follow) {
        if (!Float.isFinite(natural) || natural < 0) {
            return;
        }
        naturalSize = natural;
        if (!initialized) {
            size.jumpTo(phase == Phase.HIDDEN ? 0f : natural);
            initialized = true;
            return;
        }
        boolean retarget = phase == Phase.EXPANDING
                || (phase == Phase.SHOWN && follow);
        if (retarget && Math.abs(size.getTarget() - natural) > SIZE_TOLERANCE) {
            size.setTarget(natural, nowNanos);
        }
    }

    /** Snaps to the measured size; used while the preview scale changes so the HUD stays rigid. */
    void snapSize() {
        if (phase == Phase.SHOWN || phase == Phase.EXPANDING) {
            size.jumpTo(naturalSize);
        }
    }

    void advance(long nowNanos) {
        switch (phase) {
            case SHOWN, EXPANDING -> {
                size.update(nowNanos);
                if (phase == Phase.EXPANDING && size.isSettled(SIZE_TOLERANCE, 1f)) {
                    size.jumpTo(size.getTarget());
                    fadeTo(1f, nowNanos);
                    phase = Phase.FADING_IN;
                }
            }
            case FADING_OUT -> {
                if (tickAlpha(nowNanos)) {
                    size.setTarget(0f, nowNanos);
                    phase = Phase.COLLAPSING;
                }
            }
            case COLLAPSING -> {
                size.update(nowNanos);
                if (size.getValue() <= SIZE_TOLERANCE && size.isSettled(SIZE_TOLERANCE, 0.5f)) {
                    size.jumpTo(0f);
                    phase = Phase.HIDDEN;
                }
            }
            case FADING_IN -> {
                if (tickAlpha(nowNanos)) {
                    alpha = 1f;
                    phase = Phase.SHOWN;
                }
            }
            default -> {
            }
        }
    }

    private void fadeTo(float target, long nowNanos) {
        alphaFrom = alpha;
        alphaTo = target;
        alphaStartNanos = nowNanos;
    }

    private boolean tickAlpha(long nowNanos) {
        float t = Math.clamp((nowNanos - alphaStartNanos) / (FADE_SECONDS * 1_000_000_000f), 0f, 1f);
        alpha = alphaFrom + (alphaTo - alphaFrom) * Easing.EASE_IN_OUT_CUBIC.getInterpolation(t);
        if (t >= 1f) {
            alpha = alphaTo;
            return true;
        }
        return false;
    }
}
