package indi.etern.musichud.client.ui.render.gpu;

import icyllis.arc3d.granite.Recording;
import icyllis.arc3d.granite.RecordingContext;
import icyllis.modernui.core.Core;
import indi.etern.musichud.MusicHud;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Hand-off point for partial UI recordings. The UI thread snaps what it has recorded once all blur
 * sources are in, and the render thread executes each recording, runs the blur requests that belong
 * to it, and only then executes the next recording. Blur results are therefore ready before any
 * compositing that happens in a later segment.
 * <p>
 * A frame's partial recordings are consumed together with that frame's main recording; executing
 * them earlier would display a half-drawn frame while the UI thread is still recording it.
 */
public final class MidFrameCommit {
    public record Commit(Recording recording, int batch) {
    }

    private static final Logger LOGGER = MusicHud.getLogger(MidFrameCommit.class);
    private static final FrameSegments<Recording, Commit> FRAMES = new FrameSegments<>(
            commit -> SceneBlurSlot.discardBatch(commit.batch()), commit -> commit.recording().close());
    private static int batch;

    private MidFrameCommit() {
    }

    /** Current batch number; requests made while recording belong to it. */
    public static int currentBatch() {
        return batch;
    }

    /** UI thread: snaps the recording made so far when at least one blur is queued. */
    public static void commitIfPending() {
        commitIfPending(null);
    }

    /**
     * UI thread: snaps {@code context} (or the UI recording context when null). Blur sources live in
     * their own context, so snapping them leaves the main UI recording in one piece.
     */
    public static void commitIfPending(@Nullable RecordingContext context) {
        if (context != null) {
            BlurRecordingContext.cleanupIfDue();
        }
        if (!SceneBlurSlot.hasPending(batch)) {
            return;
        }
        int current = batch++;
        Recording recording;
        try {
            recording = context != null ? context.snap() : Core.requireUiRecordingContext().snap();
        } catch (RuntimeException | Error failure) {
            SceneBlurSlot.discardBatch(current);
            throw failure;
        }
        if (recording == null) {
            SceneBlurSlot.discardBatch(current);
            LOGGER.warn("Failed to record a partial UI frame at batch {}", current);
        } else {
            FRAMES.add(new Commit(recording, current));
        }
    }

    public static void seal(@Nullable Recording main) {
        FRAMES.seal(main);
    }

    public static void cancel(Recording main) {
        FRAMES.cancel(main);
    }

    public static boolean run(Recording main, Predicate<Commit> consume) {
        return FRAMES.run(main, consume);
    }
}
