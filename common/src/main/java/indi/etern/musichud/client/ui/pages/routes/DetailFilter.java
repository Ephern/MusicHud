package indi.etern.musichud.client.ui.pages.routes;

import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.widget.ScrollView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.layouts.VirtualizedListLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** UI-thread state. Workers only see a snapshot and never touch views. */
final class DetailFilter<T> {
    private final ScrollView scroll;
    private final VirtualizedListLayout<?, ?> list;
    private final Function<T, DetailSearchIndex> indexer;
    private final BiConsumer<List<T>, Boolean> render;
    private List<T> items = List.of();
    private List<DetailSearchIndex> index = List.of();
    private String query = "";
    private final AtomicInteger generation = new AtomicInteger();
    private int savedScroll;
    private int targetScroll = -1;
    private boolean pending;
    private boolean disposed;

    DetailFilter(ScrollView scroll, VirtualizedListLayout<?, ?> list,
                 Function<T, DetailSearchIndex> indexer, BiConsumer<List<T>, Boolean> render) {
        this.scroll = scroll;
        this.list = list;
        this.indexer = indexer;
        this.render = render;
    }

    String query() {
        return query;
    }

    boolean pending() {
        return pending;
    }

    void setQuery(String value) {
        if (query.equals(value)) return;
        if (query.isBlank()) savedScroll = scroll.getScrollY();
        query = value;
        targetScroll = query.isBlank() ? savedScroll : 0;
        apply(120);
    }

    void replace(List<T> snapshot) {
        items = List.copyOf(snapshot);
        index = List.of();
        apply(0);
    }

    /** Artist pages append in order, so the old index remains a valid prefix. */
    void append(List<T> page) {
        List<T> combined = new ArrayList<>(items.size() + page.size());
        combined.addAll(items);
        combined.addAll(page);
        items = List.copyOf(combined);
        apply(0);
    }

    void reset() {
        savedScroll = 0;
        targetScroll = 0;
        replace(List.of());
    }

    void dispose() {
        disposed = true;
        generation.getAndIncrement();
    }

    private void apply(int delay) {
        if (disposed) return;
        int version = generation.incrementAndGet();
        String[] terms = DetailSearchIndex.terms(query);
        List<T> snapshot = items;
        if (terms.length == 0 || snapshot.isEmpty()) {
            display(version, snapshot);
            return;
        }
        pending = true;
        List<DetailSearchIndex> prefix = index;
        CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS, MusicHud.EXECUTOR).execute(() -> {
            if (version != generation.get()) return;
            List<DetailSearchIndex> documents = prefix;
            if (prefix.size() < snapshot.size()) {
                documents = new ArrayList<>(prefix);
                for (int i = prefix.size(); i < snapshot.size(); i++) {
                    if (version != generation.get()) return;
                    documents.add(indexer.apply(snapshot.get(i)));
                }
            }
            List<T> matches = new ArrayList<>();
            for (int i = 0; i < snapshot.size(); i++) {
                if (version != generation.get()) return;
                if (documents.get(i).matches(terms)) matches.add(snapshot.get(i));
            }
            List<DetailSearchIndex> ready = documents;
            MuiModApi.postToUiThread(() -> {
                if (version != generation.get()) return;
                index = ready;
                display(version, matches);
            });
        });
    }

    private void display(int version, List<T> results) {
        pending = false;
        int y = targetScroll;
        targetScroll = -1;
        if (y == 0) scroll.scrollTo(0, 0);
        render.accept(results, y >= 0);
        if (y > 0) restoreScroll(version, y);
    }

    private void restoreScroll(int version, int y) {
        OneShotPreDrawListener.add(scroll, () -> {
            if (version != generation.get()) return;
            // Restored rows start at zero height, so the first layout can clamp the offset.
            scroll.scrollTo(0, y);
            if (scroll.getScrollY() < y && list.hasRunningItemAnimations()) {
                restoreScroll(version, y);
            }
        });
    }
}
