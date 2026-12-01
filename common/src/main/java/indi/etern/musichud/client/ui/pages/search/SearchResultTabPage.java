package indi.etern.musichud.client.ui.pages.search;

import icyllis.modernui.animation.MotionEasingUtils;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.api.SearchType;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import lombok.Getter;
import lombok.NonNull;
import lombok.SneakyThrows;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class SearchResultTabPage extends FrameLayout {
    @Getter
    private final ViewPager pager;
    private int contentTopInset;

    public SearchResultTabPage(Context context) {
        super(context);

        pager = new ViewPager(context);
        {
            pager.setAdapter(new ResultAdapter());
            pager.setFocusableInTouchMode(true);
            pager.setKeyboardNavigationCluster(true);

            OneShotPreDrawListener.add(pager, () -> {
                //noinspection UnstableApiUsage
                var animator = ObjectAnimator.ofFloat(pager,
                        View.ROTATION_Y, pager.isLayoutRtl() ? -45 : 45, 0);
                animator.setInterpolator(MotionEasingUtils.MOTION_EASING_EMPHASIZED);
                animator.start();
            });
        }

        var pagerLp = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
        pagerLp.gravity = Gravity.TOP;
        addView(pager, pagerLp);

        addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (pager.getAdapter() instanceof ResultAdapter adapter) {
                    adapter.unregisterAllListeners();
                }
                clearResult();
            }
        });
    }

    /**
     * Keeps every page's content below the floating bar while still drawing it under the bar.
     */
    public void setContentTopInset(int inset) {
        if (contentTopInset == inset) {
            return;
        }
        contentTopInset = inset;
        for (int i = 0; i < pager.getChildCount(); i++) {
            //noinspection UnstableApiUsage
            if (pager.getChildAt(i) instanceof ClampingScrollView scrollView) {
                applyContentTopInset(scrollView);
            }
        }
    }

    @SuppressWarnings("UnstableApiUsage")
    private void applyContentTopInset(ClampingScrollView scrollView) {
        if (scrollView.getPaddingTop() != contentTopInset) {
            scrollView.setPadding(scrollView.getPaddingLeft(), contentTopInset,
                    scrollView.getPaddingRight(), scrollView.getPaddingBottom());
        }
    }

    public void bindBar(SegmentedBar tabBar) {
        tabBar.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override
            public void onPageSelected(int position) {
                tabBar.setSelectedIndex(position, true);
                MuiModApi.postToUiThread(() -> {
                    SearchView instance = SearchView.getInstance();
                    if (instance != null) {
                        instance.refreshSearch(false);
                    }
                });
            }
        });
    }

    public void clearResult() {
        MuiModApi.postToUiThread(() -> {
            SearchAlbumResultView.setResult(null);
            SearchArtistResultView.setResult(null);
            SearchPlaylistResultView.setResult(null);
            SearchMusicResultView.setResult(null);
            if (pager.getAdapter() != null) {
                pager.getAdapter().notifyDataSetChanged();
            }
        });
    }

    private class ResultAdapter extends PagerAdapter {
        private final Map<View, Consumer<SearchView.SearchMeta>> registeredListeners = new HashMap<>();

        @Override
        public int getCount() {
            return 4; // Must match the number of SearchType values.
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            var context = container.getContext();

            //noinspection UnstableApiUsage
            ClampingScrollView sv = new ClampingScrollView(context);
            sv.setTag(position);
            sv.setClipToPadding(false);
            applyContentTopInset(sv);

            ProgressBar loadingMoreProgressBar = new ProgressBar(context);
            loadingMoreProgressBar.setVisibility(INVISIBLE);
            loadingMoreProgressBar.setIndeterminate(true);

            TextView noMoreResultText = new TextView(getContext());
            noMoreResultText.setText(I18n.get(MusicHud.MOD_ID + ".text.searchNoMoreResult"));
            noMoreResultText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            noMoreResultText.setTextSize(Theme.TEXT_SIZE_NORMAL);
            noMoreResultText.setTextAlignment(TEXT_ALIGNMENT_CENTER);
            noMoreResultText.setVisibility(INVISIBLE);

            sv.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                checkInfiniteScroll(scrollY, sv);
            });
            container.addView(sv);

            SearchType searchType;
            ViewGroup layout = switch (position) {
                case 0 -> {
                    searchType = SearchType.MUSIC;
                    yield new SearchMusicResultView(context);
                }
                case 1 -> {
                    searchType = SearchType.PLAYLIST;
                    yield new SearchPlaylistResultView(context);
                }
                case 2 -> {
                    searchType = SearchType.ALBUM;
                    yield new SearchAlbumResultView(context);
                }
                case 3 -> {
                    searchType = SearchType.ARTIST;
                    yield new SearchArtistResultView(context);
                }
                default -> {
                    searchType = SearchType.MUSIC;
                    yield new SearchMusicResultView(context);
                }
            };
            Consumer<SearchView.SearchMeta> refreshListener = (searchMeta) -> {
                if (searchMeta.getSearchType() == searchType) {
                    CompletableFuture<SearchView.CompletingType> pendingFuture = searchMeta.pendingFuture;
                    checkFuture(noMoreResultText, loadingMoreProgressBar, pendingFuture);
                }
            };
            SearchView instance = SearchView.getInstance();
            if (instance != null) {
                instance.getSearchRefreshListeners().add(refreshListener);
                registeredListeners.put(sv, refreshListener);
            }

            LinearLayout ll = new LinearLayout(context);
            ll.setOrientation(LinearLayout.VERTICAL);

            var vgParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            vgParams.gravity = Gravity.CENTER_HORIZONTAL;
            ll.addView(layout, vgParams);

            var footer = new FrameLayout(context);
            ll.addView(footer, new LinearLayout.LayoutParams(MATCH_PARENT, dp(80)));
            footer.addView(loadingMoreProgressBar,
                    new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
            footer.addView(noMoreResultText,
                    new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));

            var llParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            llParams.gravity = Gravity.CENTER_HORIZONTAL;
            sv.addView(ll, llParams);

            return sv;
        }

        private void checkInfiniteScroll(int scrollY, @SuppressWarnings("UnstableApiUsage") ClampingScrollView sv) {
            if (sv.getChildCount() > 0) {
                View child = sv.getChildAt(0);
                int contentHeight = child.getHeight();
                int viewHeight = sv.getHeight();
                // The scroll range includes the padding, which holds the floating bar's inset.
                int maxScroll = Math.max(0, contentHeight + sv.getPaddingTop() + sv.getPaddingBottom() - viewHeight);
                int threshold = sv.dp(100);

                if (maxScroll - scrollY <= threshold) {
                    SearchView instance = SearchView.getInstance();
                    if (instance != null) {
                        instance.loadMoreSearchResult();
                    }
                }
            }
        }

        @SneakyThrows
        private void checkFuture(TextView noMoreResultText, ProgressBar loadingProgressBar, CompletableFuture<SearchView.CompletingType> completableFuture) {
            if (!completableFuture.isDone()) {
                MuiModApi.postToUiThread(() -> {
                    if (noMoreResultText.getVisibility() != INVISIBLE) {
                        noMoreResultText.setVisibility(INVISIBLE);
                    }
                    if (loadingProgressBar.getVisibility() != VISIBLE) {
                        loadingProgressBar.setVisibility(VISIBLE);
                    }
                });
                completableFuture.thenAccept(result -> {
                    MuiModApi.postToUiThread(() -> {
                        if (result == SearchView.CompletingType.NO_MORE_RESULT) {
                            noMoreResultText.setVisibility(VISIBLE);
                            noMoreResultText.setText(I18n.get(MusicHud.MOD_ID + ".text.searchNoMoreResult"));
                        } else {
                            noMoreResultText.setVisibility(INVISIBLE);
                        }
                        loadingProgressBar.setVisibility(INVISIBLE);
                    });
                });
            } else {
                SearchView.CompletingType result = completableFuture.get();
                if (result == SearchView.CompletingType.NO_MORE_RESULT) {
                    noMoreResultText.setVisibility(VISIBLE);
                    noMoreResultText.setText(I18n.get(MusicHud.MOD_ID + ".text.searchNoMoreResult"));
                } else {
                    noMoreResultText.setVisibility(INVISIBLE);
                }
                loadingProgressBar.setVisibility(INVISIBLE);
            }
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            if (object instanceof View view) {
                container.removeView(view);
                SearchView instance = SearchView.getInstance();
                if (instance != null) {
                    Consumer<SearchView.SearchMeta> listener = registeredListeners.remove(object);
                    if (listener != null) {
                        instance.getSearchRefreshListeners().remove(listener);
                    }
                }
            }
        }

        void unregisterAllListeners() {
            SearchView instance = SearchView.getInstance();
            if (instance != null) {
                instance.getSearchRefreshListeners().removeAll(registeredListeners.values());
            }
            registeredListeners.clear();
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }
    }
}
