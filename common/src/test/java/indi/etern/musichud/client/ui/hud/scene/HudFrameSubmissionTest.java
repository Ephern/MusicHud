package indi.etern.musichud.client.ui.hud.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudFrameSubmissionTest {
    @Test
    void openingEditorAfterHudHookDefersOwnershipUntilNextFrame() {
        HudFrameSubmission submission = new HudFrameSubmission();
        assertFalse(submission.previewFor(0, false));
        assertTrue(submission.tryClaim(0, true, false));
        assertFalse(submission.previewFor(0, true));
        assertFalse(submission.tryClaim(0, true, true));
        assertTrue(submission.tryClaim(1, true, true));
    }

    @Test
    void closingEditorAfterSkippedHudHookRetainsPreviewForThisFrame() {
        HudFrameSubmission submission = new HudFrameSubmission();
        assertTrue(submission.previewFor(7, true));
        assertFalse(submission.tryClaim(7, false, false));
        assertTrue(submission.tryClaim(7, false, true));
        assertFalse(submission.tryClaim(7, false, true));
        assertTrue(submission.tryClaim(8, false, false));
    }

    @Test
    void secondHudEntryCannotResubmitTheSameFrame() {
        HudFrameSubmission submission = new HudFrameSubmission();
        assertTrue(submission.tryClaim(3, false, false));
        assertFalse(submission.tryClaim(3, false, false));
        assertTrue(submission.tryClaim(4, false, false));
    }
}
