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
    void standardCreatesIndependentTransitions() {
        var first = StagedLayoutTransition.standard();
        var second = StagedLayoutTransition.standard();
        first.disableTransitionType(CHANGING);
        assertFalse(first.isTransitionTypeEnabled(CHANGING));
        for (int type : new int[]{CHANGING, CHANGE_APPEARING, CHANGE_DISAPPEARING, APPEARING, DISAPPEARING}) {
            assertTrue(second.isTransitionTypeEnabled(type));
        }
    }

    @Test
    void sectionBoundsFollowNestedRowsThroughFadeAndResize() {
        var sections = StagedLayoutTransition.forListSections();
        var rows = StagedLayoutTransition.standard();
        assertEquals(0f, progress(sections, CHANGING, 250), 1e-6f);
        for (int type : new int[]{CHANGE_APPEARING, CHANGE_DISAPPEARING}) {
            assertEquals(rows.getDuration(type), sections.getDuration(CHANGING));
            for (int ms = 0; ms <= rows.getDuration(type); ms++) {
                assertEquals(progress(rows, type, ms), progress(sections, CHANGING, ms), 1e-6f);
            }
        }
        assertEquals(220, rows.getDuration(CHANGING));
    }

    @Test
    void resizeOnlyIgnoresChildVisibilityChanges() {
        var transition = StagedLayoutTransition.resizeOnly();
        assertTrue(transition.isTransitionTypeEnabled(CHANGING));
        assertEquals(220, transition.getDuration(CHANGING));
        for (int type : new int[]{CHANGE_APPEARING, CHANGE_DISAPPEARING, APPEARING, DISAPPEARING}) {
            assertFalse(transition.isTransitionTypeEnabled(type));
        }
    }

    @Test
    void resizeWaitsForFadeOutAndFadeInWaitsForResize() {
        var transition = StagedLayoutTransition.standard();
        assertEquals(250, transition.getDuration(DISAPPEARING));
        assertEquals(720, transition.getDuration(APPEARING));
        assertEquals(1f, progress(transition, DISAPPEARING, 250));
        for (int type : new int[]{CHANGE_APPEARING, CHANGE_DISAPPEARING}) {
            assertEquals(470, transition.getDuration(type));
            assertEquals(0f, progress(transition, type, 250), 1e-6f);
            assertEquals(progress(transition, CHANGING, 110), progress(transition, type, 360), 1e-6f);
            assertEquals(1f, progress(transition, type, 470));
        }
        assertEquals(0f, progress(transition, APPEARING, 470), 1e-6f);
        assertEquals(1f, progress(transition, APPEARING, 720));
    }

    @Test
    void bothFadesUseCriticalDampingWithinTheirOwnPhase() {
        var transition = StagedLayoutTransition.standard();
        var spring = new SpringInterpolator(0.25f, 1f);
        for (int ms = 0; ms <= 250; ms++) {
            float expected = spring.getInterpolation(ms / 250f);
            assertEquals(expected, progress(transition, DISAPPEARING, ms), 1e-6f);
            assertEquals(expected, progress(transition, APPEARING, 470 + ms), 1e-6f);
        }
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
