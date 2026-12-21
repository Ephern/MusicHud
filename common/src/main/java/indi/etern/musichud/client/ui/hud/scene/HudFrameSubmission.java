package indi.etern.musichud.client.ui.hud.scene;

/** Render-thread only. A preview flush and the final GUI submission share one frame. */
final class HudFrameSubmission {
    private long stamp = Long.MIN_VALUE;
    private boolean preview;
    private boolean claimed;

    boolean previewFor(long frame, boolean requested) {
        if (stamp != frame) {
            stamp = frame;
            preview = requested;
            claimed = false;
        }
        return preview;
    }

    boolean tryClaim(long frame, boolean requested, boolean fromPreview) {
        if (previewFor(frame, requested) != fromPreview || claimed) return false;
        claimed = true;
        return true;
    }
}
