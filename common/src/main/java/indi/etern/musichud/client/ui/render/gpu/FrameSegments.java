package indi.etern.musichud.client.ui.render.gpu;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** The UI thread builds one frame at a time. Only sealed frames cross threads. */
final class FrameSegments<K, V> {
    private final Map<K, List<V>> sealed = new IdentityHashMap<>();
    private final List<V> pending = new ArrayList<>();
    private final Consumer<V> discard;
    private final Consumer<V> release;

    FrameSegments(Consumer<V> discard, Consumer<V> release) {
        this.discard = discard;
        this.release = release;
    }

    void add(V segment) {
        pending.add(segment);
    }

    void seal(K main) {
        if (pending.isEmpty()) return;
        List<V> frame = List.copyOf(pending);
        pending.clear();
        if (main == null) {
            free(frame, 0);
        } else {
            synchronized (sealed) {
                sealed.put(main, frame);
            }
        }
    }

    private List<V> take(K main) {
        synchronized (sealed) {
            return sealed.remove(main);
        }
    }

    void cancel(K main) {
        List<V> frame = take(main);
        if (frame != null) free(frame, 0);
    }

    private void free(List<V> frame, int completed) {
        for (int i = completed; i < frame.size(); i++) discard.accept(frame.get(i));
        frame.forEach(release);
    }

    /** Borrow each segment in order. On failure discard its requests and all successors. */
    boolean run(K main, Predicate<V> consume) {
        List<V> frame = take(main);
        if (frame == null) return true;
        int i = 0;
        try {
            for (; i < frame.size(); i++) {
                if (!consume.test(frame.get(i))) return false;
            }
            return true;
        } finally {
            free(frame, i);
        }
    }
}
