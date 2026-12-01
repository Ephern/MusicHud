package indi.etern.musichud.client.ui.layouts;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Rect;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.widget.FrameLayout;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.StaggeredFadeIn;
import lombok.Setter;

import java.util.*;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Generic windowing list: only views inside the visible window (plus a small buffer) exist.
 * Items are keyed by the adapter-provided {@code long} id, which must be unique across the
 * whole list; duplicates collapse the index/view maps and corrupt layout.
 */
public class VirtualizedListLayout<T, V extends View> extends FrameLayout {
    private static final long ANIMATION_DURATION = 400;

    public interface Adapter<T, V extends View> {
        long idOf(T item);

        V createItem(ViewGroup parent);

        void clearItem(V view);

        void bindItem(V view, T item);

        /** Id currently bound to {@code view}, or {@code -1} when unbound. Used for height caching. */
        long boundIdOf(V view);
    }

    private final Adapter<T, V> adapter;
    private List<T> items = List.of();
    private Map<Long, Integer> indexById = Map.of();
    private final Map<Long, V> activeViews = new HashMap<>();
    private final Deque<V> viewPool = new ArrayDeque<>();
    private final Map<Long, Integer> heightByItemId = new HashMap<>();
    private final List<PendingRemoval<V>> pendingRemovals = new ArrayList<>();
    private final Map<Long, AnimatorSet> runningAnimations = new HashMap<>();
    private final Map<V, ObjectAnimator> revealAnimations = new IdentityHashMap<>();
    private final Set<Long> revealedIds = new HashSet<>();
    private final Set<Long> pendingRevealIds = new LinkedHashSet<>();
    private final Deque<V> pendingRecycle = new ArrayDeque<>();
    private final Rect viewportRect = new Rect();
    private final ViewTreeObserver.OnScrollChangedListener viewportScrollListener = this::scheduleViewportUpdate;
    private ViewTreeObserver observedViewportTree;
    private boolean recyclePosted;
    private boolean staggerNewViews;
    private boolean autoUpdateWindow;
    private boolean viewportUpdatePosted;
    private boolean revealPosted;
    private int scrollY;
    private int viewportHeight;
    @Setter
    private int defaultItemHeight;

    private record PendingRemoval<V extends View>(long id, V view, int index) {
    }

    public VirtualizedListLayout(Context context, Adapter<T, V> adapter) {
        super(context);
        this.adapter = adapter;
        defaultItemHeight = dp(64);
    }

    public void resetItems(List<T> newItems) {
        cancelAllAnimations();
        revealedIds.clear();
        pendingRevealIds.clear();
        revealPosted = false;
        pendingRemovals.clear();
        for (V view : activeViews.values()) {
            cancelReveal(view);
            removeView(view);
        }
        while (!pendingRecycle.isEmpty()) {
            V view = pendingRecycle.poll();
            cancelReveal(view);
            if (view.getParent() != null) {
                removeView(view);
            }
        }
        activeViews.clear();
        viewPool.clear();
        heightByItemId.clear();
        items = filterNull(newItems);
        indexById = rebuildIndex(items);
        scheduleViewportUpdate();
        rebuildWindow();
    }

    public void syncItems(List<T> newItems) {
        Map<Long, Integer> oldIndex = indexById;
        List<T> cleanItems = filterNull(newItems);
        Map<Long, Integer> newIndex = rebuildIndex(cleanItems);
        for (long id : oldIndex.keySet()) {
            if (!newIndex.containsKey(id)) {
                removeItem(id, oldIndex.get(id));
            }
        }
        items = cleanItems;
        indexById = newIndex;
        // A post-layout viewport update will build the final window and reveal its rows.
        scheduleViewportUpdate();
        // Only defer the alpha when the page is visible; hidden pages keep the old combined
        // height+alpha insertion so nothing is left transparent offscreen.
        boolean deferAlpha = staggerNewViews && isShown();
        for (int i = 0; i < items.size(); i++) {
            long id = adapter.idOf(items.get(i));
            if (!oldIndex.containsKey(id)) {
                addItem(id, i, deferAlpha);
            }
        }
        rebuildWindow();
    }

    /**
     * Replaces item data and rebinds already-visible views in place, without touching the
     * window/recycle machinery. Use this for state/progress updates that keep the same ids;
     * it avoids the recycling churn of {@link #syncItems}.
     */
    public void updateItems(List<T> newItems) {
        List<T> cleanItems = filterNull(newItems);
        items = cleanItems;
        indexById = rebuildIndex(cleanItems);
        for (Map.Entry<Long, V> entry : activeViews.entrySet()) {
            Integer index = indexById.get(entry.getKey());
            if (index != null) {
                adapter.bindItem(entry.getValue(), cleanItems.get(index));
            }
        }
        requestLayout();
        scheduleViewportUpdate();
    }

    public void updateWindow(int scrollY, int viewportHeight) {
        this.scrollY = scrollY;
        this.viewportHeight = viewportHeight;
        rebuildWindow();
    }

    /**
     * Computes the window from the list's own visible rect, so callers nested in any scrolling
     * ancestor (headers, padding, pager) do not have to translate scroll offsets themselves.
     */
    public void updateWindowFromViewport() {
        if (!getLocalVisibleRect(viewportRect) || viewportRect.height() <= 0) {
            return;
        }
        updateWindow(viewportRect.top, viewportRect.height());
    }

    /** Keeps the window in sync with scrolling and attach/visibility changes. */
    public void setAutoUpdateWindow(boolean enabled) {
        autoUpdateWindow = enabled;
        if (enabled) {
            if (isAttachedToWindow()) {
                observeViewport();
                updateWindowFromViewport();
            }
        } else {
            stopObservingViewport();
        }
    }

    private void scheduleViewportUpdate() {
        if (!autoUpdateWindow || viewportUpdatePosted) {
            return;
        }
        viewportUpdatePosted = true;
        // The list's bounds only reflect newly set data after the next layout pass.
        OneShotPreDrawListener.add(this, () -> post(() -> {
            viewportUpdatePosted = false;
            if (autoUpdateWindow) {
                updateWindowFromViewport();
            }
        }));
    }

    private void observeViewport() {
        ViewTreeObserver tree = getViewTreeObserver();
        if (!tree.isAlive() || observedViewportTree == tree) {
            return;
        }
        stopObservingViewport();
        observedViewportTree = tree;
        tree.addOnScrollChangedListener(viewportScrollListener);
    }

    private void stopObservingViewport() {
        if (observedViewportTree != null && observedViewportTree.isAlive()) {
            observedViewportTree.removeOnScrollChangedListener(viewportScrollListener);
        }
        observedViewportTree = null;
    }

    /**
     * Reveals rows lazily: rows realized by scrolling start hidden and fade in only once they
     * intersect the viewport, so the animation happens where the player can see it.
     */
    public void setStaggerNewViews(boolean enabled) {
        staggerNewViews = enabled;
        if (!enabled) {
            revealPendingNow();
        }
    }

    /** Fades the realized rows in layout order, one batch-local delay curve per viewport. */
    public void staggerReveal() {
        if (!isShown()) {
            return;
        }
        int top = scrollY;
        int bottom = scrollY + viewportHeight;
        int rowTop = 0;
        List<Long> revealOrder = new ArrayList<>();
        for (long id : layoutIds()) {
            int rowBottom = rowTop + layoutHeight(id);
            boolean inViewport = viewportHeight <= 0 || (rowBottom > top && rowTop < bottom);
            rowTop = rowBottom;
            V view = activeViews.get(id);
            if (view == null || view.getVisibility() != VISIBLE) {
                continue;
            }
            if (!staggerNewViews || inViewport) {
                revealedIds.add(id);
                pendingRevealIds.remove(id);
                if (!runningAnimations.containsKey(id)) {
                    revealOrder.add(id);
                }
            } else if (!revealedIds.contains(id)) {
                // Buffer rows stay hidden; they fade in on the scroll that brings them into view.
                view.setAlpha(0f);
                pendingRevealIds.add(id);
            }
        }
        revealIds(revealOrder);
        schedulePendingReveal();
    }

    private void revealIds(List<Long> ids) {
        int count = ids.size();
        for (int i = 0; i < count; i++) {
            long id = ids.get(i);
            V view = activeViews.get(id);
            if (view == null || view.getVisibility() != VISIBLE) {
                continue;
            }
            cancelReveal(view);
            ObjectAnimator animator = StaggeredFadeIn.create(view, i, count);
            revealAnimations.put(view, animator);
            animator.addListener(new AnimatorListener() {
                @Override
                public void onAnimationEnd(@NonNull Animator animation) {
                    if (revealAnimations.get(view) == animator) {
                        revealAnimations.remove(view);
                    }
                }
            });
            animator.start();
        }
    }

    private void cancelReveal(V view) {
        ObjectAnimator animator = revealAnimations.remove(view);
        if (animator != null) {
            animator.cancel();
        }
    }

    /**
     * Rebinds the active view of {@code id} in place (state/progress updates), if visible.
     * Does not clear first, so state updates don't trigger appear/disappear animations.
     */
    public void notifyItemChanged(long id) {
        V view = activeViews.get(id);
        Integer index = indexById.get(id);
        if (view == null || index == null) {
            return;
        }
        adapter.bindItem(view, items.get(index));
        heightByItemId.remove(id);
        requestLayout();
        scheduleViewportUpdate();
    }

    private List<T> filterNull(List<T> list) {
        return list.stream().filter(Objects::nonNull).toList();
    }

    private Map<Long, Integer> rebuildIndex(List<T> list) {
        Map<Long, Integer> map = new HashMap<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            T item = list.get(i);
            if (item != null) {
                map.put(adapter.idOf(item), i);
            }
        }
        return map;
    }

    private void rebuildWindow() {
        if (items.isEmpty()) {
            return;
        }
        List<Long> ids = layoutIds();
        int buffer = defaultItemHeight * 2;
        int top = scrollY - buffer;
        int bottom = scrollY + viewportHeight + buffer;

        int start = 0;
        int acc = 0;
        for (int i = 0; i < ids.size(); i++) {
            int h = layoutHeight(ids.get(i));
            if (acc + h > top) {
                start = i;
                break;
            }
            acc += h;
        }
        int end = ids.size() - 1;
        acc = 0;
        for (int i = 0; i < ids.size(); i++) {
            acc += layoutHeight(ids.get(i));
            if (acc >= bottom) {
                end = i;
                break;
            }
        }

        Set<Long> needed = new HashSet<>();
        for (int i = start; i <= end; i++) {
            needed.add(ids.get(i));
        }
        for (var it = activeViews.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!needed.contains(entry.getKey()) && !runningAnimations.containsKey(entry.getKey())) {
                pendingRevealIds.remove(entry.getKey());
                recycleView(entry.getValue());
                it.remove();
            }
        }
        for (long id : needed) {
            if (!activeViews.containsKey(id) && !isPendingRemoval(id)) {
                V view = obtainView(id);
                activeViews.put(id, view);
                if (staggerNewViews && !revealedIds.contains(id)) {
                    view.setAlpha(0f);
                    pendingRevealIds.add(id);
                }
            }
        }
        schedulePendingReveal();
        requestLayout();
    }

    private void schedulePendingReveal() {
        if (!staggerNewViews || pendingRevealIds.isEmpty() || revealPosted || !isShown()) {
            return;
        }
        if (autoUpdateWindow && viewportUpdatePosted) {
            // The post-layout viewport update rebuilds the window and schedules the reveal.
            return;
        }
        revealPosted = true;
        post(this::flushPendingReveal);
    }

    /**
     * Reveals every active pending row. The realized window already contains the viewport plus
     * a small buffer, so this cannot animate more than a few rows past the visible edge.
     */
    private void flushPendingReveal() {
        revealPosted = false;
        if (!staggerNewViews || pendingRevealIds.isEmpty() || !isShown()) {
            return;
        }
        List<Long> batch = new ArrayList<>();
        for (long id : layoutIds()) {
            if (pendingRevealIds.contains(id) && activeViews.containsKey(id)
                    && !runningAnimations.containsKey(id)) {
                batch.add(id);
            }
        }
        if (batch.isEmpty()) {
            return;
        }
        pendingRevealIds.removeAll(batch);
        revealedIds.addAll(batch);
        revealIds(batch);
    }

    private void revealPendingNow() {
        if (pendingRevealIds.isEmpty()) {
            return;
        }
        for (long id : pendingRevealIds) {
            V view = activeViews.get(id);
            if (view != null) {
                view.setAlpha(1f);
            }
        }
        pendingRevealIds.clear();
    }

    private boolean isPendingRemoval(long id) {
        for (PendingRemoval<V> pr : pendingRemovals) {
            if (pr.id() == id) {
                return true;
            }
        }
        return false;
    }

    private V obtainView(long id) {
        Integer idx = indexById.get(id);
        T data = idx != null ? items.get(idx) : null;
        V view = pendingRecycle.pollFirst();
        if (view == null) {
            view = viewPool.poll();
            if (view == null) {
                view = adapter.createItem(this);
            } else {
                adapter.clearItem(view);
            }
            addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        } else {
            adapter.clearItem(view);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp != null && lp.height != WRAP_CONTENT) {
            lp.height = WRAP_CONTENT;
            view.setLayoutParams(lp);
        }
        if (data != null) {
            adapter.bindItem(view, data);
        }
        cancelReveal(view);
        view.setAlpha(1f);
        return view;
    }

    /**
     * Defers recycling: removes the view on a separate post to avoid nested removeView while
     * scrolling/layout/drawing (which can break tooltip teardown).
     */
    private void recycleView(V view) {
        cancelReveal(view);
        pendingRecycle.add(view);
        if (!recyclePosted) {
            recyclePosted = true;
            post(this::flushPendingRecycle);
        }
    }

    private void flushPendingRecycle() {
        recyclePosted = false;
        V view;
        while ((view = pendingRecycle.poll()) != null) {
            if (view.getParent() != null) {
                removeView(view);
            }
            viewPool.add(view);
        }
    }

    private void removeItem(long id, int index) {
        revealedIds.remove(id);
        pendingRevealIds.remove(id);
        V view = activeViews.remove(id);
        if (view == null) {
            heightByItemId.remove(id);
            return;
        }
        cancelReveal(view);
        AnimatorSet running = runningAnimations.remove(id);
        if (running != null) {
            running.cancel();
            heightByItemId.remove(id);
            return;
        }
        pendingRemovals.add(new PendingRemoval<>(id, view, index));
        pendingRemovals.sort(Comparator.comparingInt(PendingRemoval::index));
        animateRemoval(id, view);
    }

    private boolean addItem(long id, int index, boolean deferAlpha) {
        if (!isIndexInWindow(index) || isPendingRemoval(id) || activeViews.containsKey(id)) {
            return false;
        }
        T data = items.get(index);
        V view = viewPool.poll();
        if (view == null) {
            view = adapter.createItem(this);
        } else {
            adapter.clearItem(view);
        }
        adapter.bindItem(view, data);
        view.setAlpha(0f);
        int width = getWidth();
        if (width > 0) {
            view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        } else {
            view.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        int targetHeight = view.getMeasuredHeight() > 0 ? view.getMeasuredHeight() : defaultItemHeight;
        heightByItemId.put(id, targetHeight);
        if (deferAlpha) {
            addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            activeViews.put(id, view);
            if (!revealedIds.contains(id)) {
                pendingRevealIds.add(id);
            }
        } else {
            addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, 0));
            activeViews.put(id, view);
            animateInsertion(id, view, targetHeight);
        }
        return true;
    }

    private boolean isIndexInWindow(int index) {
        int buffer = defaultItemHeight * 2;
        int top = scrollY - buffer;
        int bottom = scrollY + viewportHeight + buffer;
        int acc = 0;
        for (int i = 0; i < items.size(); i++) {
            int h = layoutHeight(adapter.idOf(items.get(i)));
            if (i == index) {
                return acc + h > top && acc < bottom;
            }
            acc += h;
        }
        return false;
    }

    private void animateInsertion(long id, V view, int targetHeight) {
        ValueAnimator heightAnim = ValueAnimator.ofFloat(0, targetHeight);
        heightAnim.setDuration(ANIMATION_DURATION);
        heightAnim.setInterpolator(Easing.EASE_IN_OUT_QUINT);
        heightAnim.addUpdateListener(anim -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            lp.height = Math.round((float) anim.getAnimatedValue());
            view.setLayoutParams(lp);
        });
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 1f);
        alphaAnim.setDuration(ANIMATION_DURATION);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(heightAnim, alphaAnim);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationCancel(@NonNull Animator animation) {
                recycleViewIfAttached(view);
            }

            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                runningAnimations.remove(id);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                lp.height = WRAP_CONTENT;
                view.setLayoutParams(lp);
                view.setAlpha(1f);
                heightByItemId.put(id, targetHeight);
                requestLayout();
            }
        });
        runningAnimations.put(id, set);
        set.start();
    }

    private void animateRemoval(long id, V view) {
        int start = heightByItemId.getOrDefault(id, defaultItemHeight);
        ValueAnimator heightAnim = ValueAnimator.ofFloat(start, 0);
        heightAnim.setDuration(ANIMATION_DURATION);
        heightAnim.setInterpolator(Easing.EASE_IN_OUT_QUINT);
        heightAnim.addUpdateListener(anim -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
            lp.height = Math.round((float) anim.getAnimatedValue());
            view.setLayoutParams(lp);
        });
        ObjectAnimator alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0f);
        alphaAnim.setDuration(ANIMATION_DURATION);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(heightAnim, alphaAnim);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationCancel(@NonNull Animator animation) {
                recycleViewIfAttached(view);
            }

            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                runningAnimations.remove(id);
                pendingRemovals.removeIf(pr -> pr.id() == id);
                heightByItemId.remove(id);
                recycleViewIfAttached(view);
                requestLayout();
            }
        });
        runningAnimations.put(id, set);
        set.start();
    }

    private void recycleViewIfAttached(V view) {
        if (view.getParent() != null) {
            recycleView(view);
        }
    }

    private List<Long> layoutIds() {
        List<Long> ids = new ArrayList<>(items.size() + pendingRemovals.size());
        int pendingIdx = 0;
        for (int i = 0; i < items.size(); i++) {
            while (pendingIdx < pendingRemovals.size() && pendingRemovals.get(pendingIdx).index() <= i) {
                ids.add(pendingRemovals.get(pendingIdx++).id());
            }
            ids.add(adapter.idOf(items.get(i)));
        }
        while (pendingIdx < pendingRemovals.size()) {
            ids.add(pendingRemovals.get(pendingIdx++).id());
        }
        return ids;
    }

    private V viewForId(long id) {
        V view = activeViews.get(id);
        if (view != null) {
            return view;
        }
        for (PendingRemoval<V> pr : pendingRemovals) {
            if (pr.id() == id) {
                return pr.view();
            }
        }
        return null;
    }

    private int layoutHeight(long id) {
        V view = viewForId(id);
        if (view != null && view.getLayoutParams() != null && runningAnimations.containsKey(id)) {
            return view.getLayoutParams().height;
        }
        return heightByItemId.getOrDefault(id, defaultItemHeight);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        for (V view : activeViews.values()) {
            long id = adapter.boundIdOf(view);
            if (id >= 0 && !runningAnimations.containsKey(id) && view.getMeasuredHeight() > 0) {
                heightByItemId.put(id, view.getMeasuredHeight());
            }
        }
        int total = 0;
        for (long id : layoutIds()) {
            total += layoutHeight(id);
        }
        setMeasuredDimension(getMeasuredWidth(), total);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        // Collapse any attached child that is not part of the current layout set. Views queued
        // for deferred recycling would otherwise keep their previous bounds and linger as a
        // stray, un-laid-out box.
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(0, 0, 0, 0);
        }
        int y = 0;
        for (long id : layoutIds()) {
            int h = layoutHeight(id);
            V view = viewForId(id);
            if (view != null) {
                view.layout(0, y, width, y + h);
            }
            y += h;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (autoUpdateWindow) {
            observeViewport();
            scheduleViewportUpdate();
        }
        schedulePendingReveal();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            if (autoUpdateWindow) {
                if (isAttachedToWindow()) {
                    observeViewport();
                }
                scheduleViewportUpdate();
            }
            schedulePendingReveal();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelAllAnimations();
        stopObservingViewport();
        viewportUpdatePosted = false;
        revealedIds.clear();
        pendingRevealIds.clear();
        revealPosted = false;
        for (ObjectAnimator animator : new ArrayList<>(revealAnimations.values())) {
            animator.cancel();
        }
        revealAnimations.clear();
        pendingRemovals.clear();
        pendingRecycle.clear();
        activeViews.clear();
        viewPool.clear();
        heightByItemId.clear();
        // Detach children too: clearing the maps alone leaves them attached at stale bounds.
        removeAllViews();
    }

    private void cancelAllAnimations() {
        for (AnimatorSet animator : new ArrayList<>(runningAnimations.values())) {
            animator.cancel();
        }
        runningAnimations.clear();
    }
}
