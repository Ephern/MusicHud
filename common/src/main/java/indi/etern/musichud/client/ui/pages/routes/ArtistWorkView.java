package indi.etern.musichud.client.ui.pages.routes;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ProgressBar;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.music.IdentifiedBeans;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.etern.musichud.client.utils.ui.StagedLayoutTransition;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntFunction;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class ArtistWorkView<T extends IdentifiedBeans> extends ScrollView {
    private final ArtistPagination<T> cursor = new ArtistPagination<>();
    private final IntFunction<CompletableFuture<ArtistWorkPage<T>>> load;
    private final DetailFilter<T> filter;
    private final VirtualizedListLayout<?, ?> list;
    private final TextView noMatches;
    private final ProgressBar progress;
    private final TextView status;
    private final Button retry;
    private final Runnable check = this::checkNextPage;
    private boolean active;
    private boolean empty = true;

    ArtistWorkView(Context context, TextView noMatches, VirtualizedListLayout<?, ?> list, BiConsumer<List<T>, Boolean> render,
                   Function<T, DetailSearchIndex> indexer, IntFunction<CompletableFuture<ArtistWorkPage<T>>> load) {
        super(context);
        this.load = load;
        this.noMatches = noMatches;
        this.list = list;
        setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        setClipToPadding(false);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        list.setItemTransition(StagedLayoutTransition.standard());
        list.setAutoUpdateWindow(true);
        content.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        // Reserve the same scroll range even between requests.
        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER);
        footer.setBaselineAligned(false);
        content.addView(footer, new LinearLayout.LayoutParams(MATCH_PARENT, dp(80)));
        progress = new ProgressBar(context);
        progress.setIndeterminate(true);
        footer.addView(progress, new LinearLayout.LayoutParams(dp(48), dp(48)));
        status = new TextView(context);
        status.setTextSize(Theme.TEXT_SIZE_NORMAL);
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        status.setGravity(Gravity.CENTER);
        footer.addView(status, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        retry = new Button(context);
        retry.setText(I18n.get(MusicHud.MOD_ID + ".button.retry"));
        retry.setOnClickListener(v -> {
            if (active && cursor.failed()) loadPage();
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        retryParams.setMargins(dp(12), 0, 0, 0);
        footer.addView(retry, retryParams);

        filter = new DetailFilter<>(this, list, indexer, (results, filterChanged) -> {
            empty = results.isEmpty();
            // The list's visible rect can be smaller than the viewport after filtering.
            if (filterChanged && getHeight() > 0) {
                list.updateWindow(getScrollY(), getHeight() - getPaddingTop() - getPaddingBottom());
            }
            render.accept(results, filterChanged);
            updateStatus();
            // The scroll range changes without a scroll event when a filter hides a page.
            OneShotPreDrawListener.add(this, this::scheduleCheck);
        });
        updateStatus();
        setOnScrollChangeListener((v, x, y, oldX, oldY) -> scheduleCheck());
        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> scheduleCheck());
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> scheduleCheck());
    }

    void setActive(boolean active) {
        this.active = active;
        if (active) {
            updateStatus();
            post(list::updateWindowFromViewport);
        }
        scheduleCheck();
    }

    void dispose() {
        setActive(false);
        cursor.reset();
        filter.dispose();
    }

    void refresh() {
        cursor.reset();
        filter.reset();
        scheduleCheck();
    }

    String query() {
        return filter.query();
    }

    void filter(String query) {
        filter.setQuery(query);
        if (filter.pending()) updateStatus();
    }

    private void scheduleCheck() {
        removeCallbacks(check);
        if (active && isAttachedToWindow()) post(check);
    }

    private static long now() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    private void checkNextPage() {
        if (!active || !isShown() || getHeight() == 0 || filter.pending()) return;
        long delay = cursor.delay(now());
        if (delay < 0) return;
        int remaining = list.getBottom() + getPaddingTop() + getPaddingBottom() - getHeight() - getScrollY();
        if (!empty && cursor.offset() != 0 && remaining > dp(100)) return;
        if (delay > 0) {
            postDelayed(check, delay);
        } else {
            loadPage();
        }
    }

    private void loadPage() {
        int request = cursor.start(now());
        updateStatus();
        load.apply(cursor.offset()).whenComplete((page, error) -> MuiModApi.postToUiThread(() -> {
            if (!cursor.current(request)) return;
            if (error != null || page == null) {
                cursor.fail();
                updateStatus();
                return;
            }
            filter.append(cursor.finish(page));
        }));
    }

    private void updateStatus() {
        boolean filteredEmpty = empty && !query().isBlank();
        boolean finished = !cursor.more() && !filter.pending();
        // All tabs and sort orders share the centered message. Late results belong to their own page.
        if (active) noMatches.setVisibility(finished && filteredEmpty ? VISIBLE : GONE);
        boolean searching = filteredEmpty && !finished && !cursor.failed();
        progress.setVisibility(cursor.loading() || searching ? VISIBLE : GONE);
        retry.setVisibility(cursor.failed() ? VISIBLE : GONE);
        if (cursor.failed() || (finished && !filteredEmpty)) {
            String key = cursor.failed() ? ".text.artistLoadFailed" : ".text.searchNoMoreResult";
            status.setText(I18n.get(MusicHud.MOD_ID + key));
            status.setVisibility(VISIBLE);
        } else {
            status.setVisibility(GONE);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(check);
        super.onDetachedFromWindow();
    }
}
