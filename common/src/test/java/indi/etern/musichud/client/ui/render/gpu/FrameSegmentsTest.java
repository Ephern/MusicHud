package indi.etern.musichud.client.ui.render.gpu;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FrameSegmentsTest {
    private final List<Integer> discarded = new ArrayList<>();
    private final List<Integer> released = new ArrayList<>();
    private final FrameSegments<Object, Integer> frames = new FrameSegments<>(discarded::add, released::add);

    @Test
    void nextFrameCanBeRecordedBeforePreviousFrameRuns() {
        // Equal values must still represent distinct recording identities.
        record Frame(int value) {}
        Frame first = new Frame(1);
        Frame second = new Frame(1);
        frames.add(1);
        frames.seal(first);
        frames.add(2);
        frames.seal(second);
        frames.add(3);
        assertTrue(frames.run(first, segment -> segment == 1));
        assertEquals(List.of(1), released);
        assertTrue(frames.run(second, segment -> segment == 2));
        assertEquals(List.of(1, 2), released);
        assertTrue(discarded.isEmpty());
        frames.seal(null);
        assertEquals(List.of(3), discarded);
        assertEquals(List.of(1, 2, 3), released);
    }

    @Test
    void failedSegmentStopsBeforeDependentWorkAndReleasesOnce() {
        Object main = new Object();
        frames.add(1);
        frames.add(2);
        frames.add(3);
        frames.seal(main);
        List<Integer> attempted = new ArrayList<>();
        assertFalse(frames.run(main, segment -> {
            attempted.add(segment);
            return segment != 2;
        }));
        frames.cancel(main);
        assertEquals(List.of(1, 2), attempted);
        assertEquals(List.of(2, 3), discarded);
        assertEquals(List.of(1, 2, 3), released);
    }

    @Test
    void cancellationAndExceptionLeaveNoSegmentsBehind() {
        Object main = new Object();
        frames.add(1);
        frames.seal(main);
        frames.cancel(main);
        assertTrue(frames.run(main, ignored -> fail("Cancelled frame ran")));
        frames.add(2);
        frames.add(3);
        frames.seal(main);
        assertThrows(IllegalStateException.class, () -> frames.run(main, ignored -> {
            throw new IllegalStateException();
        }));
        assertEquals(List.of(1, 2, 3), discarded);
        assertEquals(discarded, released);
    }
}
