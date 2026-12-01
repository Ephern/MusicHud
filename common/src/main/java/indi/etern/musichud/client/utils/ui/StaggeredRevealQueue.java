package indi.etern.musichud.client.utils.ui;

import icyllis.modernui.graphics.Rect;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewTreeObserver;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Queues rows until their host is visible, then reveals only the rows that intersect the
 * viewport. Rows below the fold stay hidden and are revealed in their own batch as they are
 * scrolled in, so a wave never plays offscreen before it can be seen.
 */
public final class StaggeredRevealQueue {
    private final List<View> pending = new ArrayList<>();
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::onScrollChanged;
    private View observedHost;
    private ViewTreeObserver observedTree;
    private boolean revealScheduled;

    public void clear() {
        stopObserving();
        revealScheduled = false;
        for (View view : pending) {
            view.setAlpha(1f);
        }
        pending.clear();
    }

    public void queue(@NotNull List<? extends View> rows) {
        for (View row : rows) {
            row.setAlpha(0f);
        }
        pending.addAll(rows);
    }

    public void flushIfShown(@NotNull View host) {
        if (pending.isEmpty() || !host.isShown()) {
            return;
        }
        observe(host);
        // Let the freshly added rows finish their first measure/layout/draw before starting the
        // animators; otherwise a costly list can consume the whole fade before it is ever visible.
        if (revealScheduled) {
            return;
        }
        revealScheduled = true;
        OneShotPreDrawListener.add(host, () -> host.post(() -> {
            revealScheduled = false;
            revealVisible(host);
        }));
    }

    private void onScrollChanged() {
        View host = observedHost;
        if (host == null || pending.isEmpty() || revealScheduled) {
            return;
        }
        revealScheduled = true;
        host.post(() -> {
            revealScheduled = false;
            revealVisible(host);
        });
    }

    private void revealVisible(@NotNull View host) {
        if (pending.isEmpty() || !host.isShown()) {
            return;
        }
        Rect visibleRect = new Rect();
        List<View> visible = new ArrayList<>();
        for (Iterator<View> it = pending.iterator(); it.hasNext(); ) {
            View row = it.next();
            if (row.isAttachedToWindow() && row.getGlobalVisibleRect(visibleRect)) {
                it.remove();
                visible.add(row);
            }
        }
        if (visible.isEmpty()) {
            return;
        }
        StaggeredFadeIn.playBatch(visible);
        if (pending.isEmpty()) {
            stopObserving();
        }
    }

    private void observe(@NotNull View host) {
        ViewTreeObserver tree = host.getViewTreeObserver();
        if (!tree.isAlive() || (observedHost == host && observedTree == tree)) {
            return;
        }
        stopObserving();
        observedHost = host;
        observedTree = tree;
        // A pre-draw scheduled before a detach may never fire; allow the first frame to reschedule.
        revealScheduled = false;
        tree.addOnScrollChangedListener(scrollListener);
    }

    private void stopObserving() {
        if (observedTree != null && observedTree.isAlive()) {
            observedTree.removeOnScrollChangedListener(scrollListener);
        }
        observedHost = null;
        observedTree = null;
    }
}
