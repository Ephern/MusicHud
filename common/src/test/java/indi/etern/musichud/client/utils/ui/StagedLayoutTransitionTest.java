package indi.etern.musichud.client.utils.ui;

import org.junit.jupiter.api.Test;

import static icyllis.modernui.animation.LayoutTransition.*;
import static org.junit.jupiter.api.Assertions.*;

class StagedLayoutTransitionTest {
    private static float progress(StagedLayoutTransition transition, int type, int ms) {
        long duration = transition.getDuration(type);
        return transition.getInterpolator(type).getInterpolation(duration == 0 ? 1f : (float) ms / duration);
    }

    @Test
    void resizeWaitsForFadeOutAndFadeInWaitsForResize() {
        var transition = new StagedLayoutTransition(80, 220, 100);
        assertEquals(1f, progress(transition, DISAPPEARING, 80));
        for (int type : new int[]{CHANGE_APPEARING, CHANGE_DISAPPEARING}) {
            assertEquals(0f, progress(transition, type, 80), 1e-6f);
            assertEquals(progress(transition, CHANGING, 110), progress(transition, type, 190), 1e-6f);
            assertEquals(1f, progress(transition, type, 300));
        }
        assertEquals(0f, progress(transition, APPEARING, 300));
        assertTrue(progress(transition, APPEARING, 350) > 0f);
        assertEquals(1f, progress(transition, APPEARING, 400));
    }

    @Test
    void boundsAreMonotoneAndCanBeSampledOutOfOrder() {
        var transition = new StagedLayoutTransition(0, 200, 0);
        float previous = 0f;
        for (int ms = 0; ms <= 200; ms++) {
            float value = progress(transition, CHANGING, ms);
            assertTrue(value >= previous && value <= 1f);
            previous = value;
        }
        assertEquals(1f, previous);
        assertEquals(0f, progress(transition, CHANGING, 0));
        SpringValue reference = new SpringValue(1f, 1f);
        reference.set(0f, 0f, 1f, 0L);
        float half = reference.update(500_000_000L);
        assertEquals(half / reference.update(1_000_000_000L), progress(transition, CHANGING, 100), 1e-6f);
    }

    @Test
    void phasesCanBeSkipped() {
        var transition = new StagedLayoutTransition(100, 0, 0);
        assertEquals(0f, progress(transition, CHANGE_DISAPPEARING, 99));
        assertEquals(1f, progress(transition, CHANGE_DISAPPEARING, 100));
        assertEquals(1f, progress(transition, APPEARING, 100));
        assertThrows(IllegalArgumentException.class, () -> new StagedLayoutTransition(0, -1, 0));
    }
}
