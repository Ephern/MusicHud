package indi.etern.musichud.client.ui.components;

import icyllis.arc3d.core.Rect2f;
import icyllis.arc3d.core.SamplingOptions;
import icyllis.arc3d.sketch.Image;
import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Choreographer;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.*;
import icyllis.modernui.graphics.pipeline.ArcCanvas;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.client.audio.NowPlayingInfo;
import indi.etern.musichud.client.dto.LyricLine;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.lyric.LineBlurRenderer;
import indi.etern.musichud.client.ui.render.gpu.BlurRecordingContext;
import indi.etern.musichud.client.ui.render.gpu.MidFrameCommit;
import indi.etern.musichud.client.ui.render.gpu.SceneOffscreen;
import indi.etern.musichud.client.utils.ui.SpringInterpolator;
import indi.etern.musichud.client.utils.ui.SpringValue;
import indi.etern.musichud.interfaces.ClientConfig;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

@SuppressWarnings("UnstableApiUsage")
public class StaggeredLyricScrollView extends ClampingScrollView {
    public static final int AUTO_RECENTER_DELAY_MILLIS = 1000;
    public static final float MAX_DELAY_MILLIS = 800;
    public static final int MANUAL_SCROLL_FADE_DURATION = 250;
    public static final float MAX_BLUR_DP = 8f;
    private static final long BLUR_IDLE_RELEASE_NANOS = 1_500_000_000L;
    private static final float DEFAULT_LYRIC_FOLLOW_RATIO = 0.1f;
    private static final int SWITCH_DURATION = 400;
    private static final int SCROLL_RESPONSE_MILLIS = 550;
    private static final float SCROLL_DAMPING = 1f;
    // Wave timing uses row indices, independent of font size.
    private static final float STAGGER_LEAD_MILLIS = 220;
    private static final float STAGGER_HEAD_STEP_MILLIS = 80;
    private static final float STAGGER_TAIL_STEP_MILLIS = 45;
    // Backward scrolls smaller than this stay on the forward (top-origin) wave.
    private static final int SCROLL_DIRECTION_SAFETY_DP = 64;
    // ModernUI applies translation twice, so each row compensates by half the scroll delta.
    private static final float SCROLL_DECOUPLE_FACTOR = 0.5f;
    // Rows share a spring curve and differ only in start time.
    private static final int ROW_RESPONSE_MILLIS = SCROLL_RESPONSE_MILLIS;
    private static final float ROW_DAMPING = 1f;
    // Short lines compress the stagger window.
    private static final int DELAY_SHORTEN_TAU_MILLIS = 200;
    private static final float MIN_DURATION_FACTOR = 0.05f;
    private static final SpringInterpolator SWITCH_INTERPOLATOR =
            new SpringInterpolator((float) SWITCH_DURATION / 1000, 0.9f);
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    // A nonzero m14 selects fractional glyph positioning in Arc3D.
    private static final Matrix SUBPIXEL_MATRIX = new Matrix(
            1f, 0f, 1e-8f,
            0f, 1f, 0f,
            0f, 0f, 1f
    );
    private static Logger logger;
    private final Map<LyricLine, LyricLineView> lyricLines = new LinkedHashMap<>();
    @Getter
    private final List<LyricLineView> lyricLineViewList = new ArrayList<>();
    private final LinearLayout container;
    private final SpringValue scrollSpring;
    private final NowPlayingInfo nowPlayingInfo = NowPlayingInfo.getInstance();
    private final AtomicReference<LyricLine> pendingHighlightLine = new AtomicReference<>();
    private final AtomicBoolean highlightScheduled = new AtomicBoolean();
    private final Paint fadeEdgePaint = new Paint();
    private final Consumer<LyricLine> lyricLineUpdateListener = this::highlightLine;
    private final Runnable autoRecenterRunnable = new Runnable() {
        @Override
        public void run() {
            if (scrollStatus == ScrollStatus.MANUAL) {
                if (MuiModApi.getElapsedTime() - lastUserScrollTime >= AUTO_RECENTER_DELAY_MILLIS) {
                    scrollStatus = ScrollStatus.IDLE;
                    recenter(false);
                } else {
                    postDelayed(this, 50);
                }
            }
        }
    };
    // DST_OUT must stay inside the offscreen layer.
    private final SceneOffscreen fadeTarget = new SceneOffscreen("musichud-lyric-fade");
    private final List<RowWave> rows = new ArrayList<>();
    @Getter
    private final int blurMargin;
    Runnable staggeringEndListener = null;
    boolean scrollFinished = false;
    @Getter
    private float lyricFollowRatio = DEFAULT_LYRIC_FOLLOW_RATIO;
    @Getter
    private int lyricFollowOffset;
    @Getter
    @Setter
    private int mainLyricSize = Theme.MAIN_LYRIC_SIZE;
    @Getter
    @Setter
    private int subLyricSize = Theme.SUB_LYRIC_SIZE;
    @Getter
    @Setter
    private int plainLyricSize = Theme.TEXT_SIZE_LARGER;
    private View topSpacer;
    private View bottomSpacer;
    @Getter
    private volatile ScrollStatus scrollStatus = ScrollStatus.FOLLOW_LYRICS;
    @Getter
    private long lastUserStartScrollTime = -AUTO_RECENTER_DELAY_MILLIS - MANUAL_SCROLL_FADE_DURATION;
    @Getter
    private long lastUserScrollTime = -AUTO_RECENTER_DELAY_MILLIS - MANUAL_SCROLL_FADE_DURATION;
    @Getter
    private int currentScrollPosition = 0;
    private LyricLine justHighlightedLyricLine;
    // Each row has an independent release deadline.
    private float[] delayMillis;
    private boolean[] staggerStarted;
    private long[] staggerStartNanos;
    private boolean backwardWave;
    private float prevScrollValue;
    private boolean prevScrollInitialized;
    // Rows release their shares of the accumulated scroll independently.
    private float cumulativeBaseOffset;
    private float baseOffsetAtRedirect;
    private boolean continueUpdate = false;
    @Setter
    @Getter
    private boolean staggeredActive;
    @Getter
    @Setter
    private boolean fadeEdgesEnabled = true;
    @Getter
    private int manualScrollFadeOffset = dp(24);
    @Getter
    @Setter
    private float fadeEdgeMaxStrength = 1.0f;
    private LinearGradient topFadeGradient;
    private LinearGradient bottomFadeGradient;
    private int cachedTopFadeHeight = -1;
    private int cachedBottomFadeHeight = -1;
    private float cachedFadeStrength = -1f;
    private Image fadeSnapshot;
    private boolean fadeIsolationDisabled;
    private boolean fadeFallbackLogged;
    private boolean suppressFade;
    private int loggedFadeWidth = -1;
    private int loggedFadeHeight = -1;
    @Getter
    private float lastTargetScrollPosition;
    private volatile MusicDetail musicDetail;
    private Collection<LyricLine> currentLyrics;
    @Nullable
    private TextView plainTextView;
    private boolean plainTextMode;
    private boolean pendingResyncToCurrent;
    // True while a finger is on the view; programmatic/layout scroll changes must not count as manual.
    private boolean pointerDown;

    public StaggeredLyricScrollView(Context context) {
        super(context);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);

        container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        // Reserve horizontal space for blur bleed.
        blurMargin = Math.max(dp(1), Math.max(
                LineBlurRenderer.maxPaddingFor(dp(MAX_BLUR_DP)),
                LineBlurRenderer.maxPaddingFor(dp(LyricLineView.BLOOM_DP))));
        params.setMargins(blurMargin, 0, blurMargin, 0);
        addView(container, params);

        nowPlayingInfo.getLyricLineUpdateListener().add(lyricLineUpdateListener);

        addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = right - left;
            int height = bottom - top;
            int lastWidth = oldRight - oldLeft;
            int lastHeight = oldBottom - oldTop;
            if ((width != lastWidth || height != lastHeight)
                    && (scrollStatus == ScrollStatus.IDLE || scrollStatus == ScrollStatus.MANUAL)) {
                recenter(false);
            }
        });

        setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> post(() -> {
            if (scrollY != oldScrollY && currentScrollPosition != scrollY) {
                currentScrollPosition = scrollY;
                checkManualScrolling();
            }
        }));

        scrollSpring = new SpringValue((float) SCROLL_RESPONSE_MILLIS / 1000, SCROLL_DAMPING);
    }

    /**
     * Sets where the highlighted line's top is parked, as a fraction of the content viewport.
     * The bottom spacer is recomputed on the next layout pass.
     */
    public void setLyricFollowRatio(float ratio) {
        float clamped = Math.clamp(ratio, 0f, 1f);
        if (clamped == lyricFollowRatio) {
            return;
        }
        lyricFollowRatio = clamped;
        requestLayout();
    }

    /** Extra offset in pixels added to the proportional anchor; may be negative. */
    public void setLyricFollowOffset(int offset) {
        if (offset == lyricFollowOffset) {
            return;
        }
        lyricFollowOffset = offset;
        requestLayout();
    }

    /** Fade band height in pixels kept at each edge while manually scrolling; 0 hides the fade. */
    public void setManualScrollFadeOffset(int offset) {
        int clamped = Math.max(0, offset);
        if (clamped == manualScrollFadeOffset) {
            return;
        }
        manualScrollFadeOffset = clamped;
        invalidate();
    }

    /**
     * Only a highlighted line that lasts tens-to-hundreds of milliseconds noticeably shortens the
     * wave; normal lines keep the full delay, very short ones bottom out at {@link
     * #MIN_DURATION_FACTOR} instead of flattening it.
     */
    private static float durationFactor(@Nullable LyricLine highlighted) {
        if (highlighted == null) return 1f;
        Duration duration = highlighted.getDuration();
        if (duration == null) return 1f;
        float x = (float) duration.toMillis() / DELAY_SHORTEN_TAU_MILLIS;
        return Math.max(MIN_DURATION_FACTOR, 1f - (float) Math.exp(-x * x));
    }

    public void switchLyrics(@Nullable MusicDetail musicDetail, @Nullable Collection<LyricLine> lyrics) {
        this.musicDetail = musicDetail;
        try {
            stopUpdateLoop();
            if (container.getChildCount() > 0) {
                ObjectAnimator slideOut = ObjectAnimator.ofFloat(container, View.TRANSLATION_X, 0, -getWidth());
                slideOut.setInterpolator(SWITCH_INTERPOLATOR);
                slideOut.setDuration(SWITCH_DURATION);
                slideOut.addListener(new AnimatorListener() {
                    @Override
                    public void onAnimationEnd(@NonNull Animator animation) {
                        justHighlightedLyricLine = null;
                        for (LyricLineView view : lyricLineViewList) {
                            view.releaseBlurResources();
                        }
                        container.removeAllViews();
                        buildLyricRows(lyrics);
                        container.setTranslationX(getWidth());
                        ObjectAnimator slideIn = ObjectAnimator.ofFloat(container, View.TRANSLATION_X, 0);
                        slideIn.setInterpolator(SWITCH_INTERPOLATOR);
                        slideIn.setDuration(SWITCH_DURATION);
                        slideIn.start();
                        if (!continueUpdate) {
                            startUpdateLoop();
                        }
                    }
                });
                slideOut.start();
            } else {
                if (!continueUpdate) {
                    startUpdateLoop();
                }
                buildLyricRows(lyrics);
            }
        } catch (Exception e) {
            if (logger == null) {
                logger = MusicHud.getLogger(StaggeredLyricScrollView.class);
            }
            logger.error("While switch lyrics", e);
        }
    }

    public boolean isShowing(MusicDetail detail, Collection<LyricLine> lyrics) {
        return musicDetail == detail && currentLyrics == lyrics;
    }

    private void buildLyricRows(Collection<LyricLine> lyrics) {
        lyricLines.clear();
        lyricLineViewList.clear();
        rows.clear();
        currentLyrics = lyrics;
        topSpacer = null;
        bottomSpacer = null;
        plainTextView = null;
        plainTextMode = false;

        if (lyrics == null) return;
        // Reveal rows after the initial scroll sync.
        container.setAlpha(0f);
        Context context = getContext();
        if (isStaticLyrics(lyrics)) {
            plainTextMode = true;
            if (!hasDisplayableLyrics(lyrics)) {
                return;
            }
            justHighlightedLyricLine = null;
            container.setTranslationY(0f);
            TextView textView = new TextView(context);
            textView.setText(joinStaticLyrics(lyrics));
            textView.setTextSize(plainLyricSize);
            textView.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            container.addView(textView, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            plainTextView = textView;
        } else {
            topSpacer = new View(context);
            container.addView(topSpacer, new LayoutParams(0, 0));

            for (LyricLine line : lyrics) {
                LyricLineView row = new LyricLineView(context, line, mainLyricSize, subLyricSize);
                container.addView(row);
                lyricLines.put(line, row);
                lyricLineViewList.add(row);
                rows.add(new RowWave(row));
            }

            bottomSpacer = new View(context);
            container.addView(bottomSpacer, new LayoutParams(MATCH_PARENT, 0));
        }

        post(() -> {
            requestLayout();
            for (int i = 0; i < lyricLineViewList.size(); i++) {
                LyricLineView line = lyricLineViewList.get(i);
                float offset = line.getTargetOffset(nowPlayingInfo.getCurrentLyricLine());
                line.setTranslationY(offset);
                rows.get(i).jumpTo(offset);
            }
            post(this::resyncToCurrentLyric);
        });
    }

    private static boolean isStaticLyrics(Collection<LyricLine> lyrics) {
        if (lyrics.isEmpty()) {
            return false;
        }
        for (LyricLine line : lyrics) {
            if (line.getType() == LyricLine.Type.NORMAL || line.getType() == LyricLine.Type.RHYTHM) {
                return false;
            }
        }
        return true;
    }

    /**
     * Shared emptiness rule for every lyric surface: timed lyrics need more than one normal line,
     * untimed ones need more than one body line (credits alone are an instrumental track).
     */
    public static boolean hasDisplayableLyrics(@Nullable Collection<LyricLine> lyrics) {
        return LyricLine.hasBodyLines(lyrics);
    }

    private static String joinStaticLyrics(Collection<LyricLine> lyrics) {
        StringBuilder builder = new StringBuilder();
        boolean first = true;
        for (LyricLine line : lyrics) {
            if (!first) {
                builder.append('\n');
            }
            builder.append(line.getText());
            first = false;
        }
        return builder.toString();
    }

    public void clearLyrics() {
        switchLyrics(null, null);
    }

    public void resyncToCurrentLyric() {
        if (!isContentLaidOut()) {
            pendingResyncToCurrent = true;
            requestLayout();
            return;
        }
        pendingResyncToCurrent = false;
        if (plainTextMode) {
            jumpToTop();
        } else {
            LyricLine current = nowPlayingInfo.getCurrentLyricLine();
            if (current != null) {
                LyricLineView target = lyricLines.get(current);
                if (target != null) {
                    justHighlightedLyricLine = current;
                    jumpToLyric(target);
                    target.emphasize();
                } else {
                    jumpToTop();
                }
            } else if (!lyricLines.isEmpty()) {
                jumpToTop();
            }
            startUpdateLoop();
        }

        container.setAlpha(1f);
    }

    private boolean isContentLaidOut() {
        // Only a layout pass after the rebuild gives valid row heights.
        return lyricLineViewList.isEmpty() || lyricLineViewList.getFirst().getHeight() > 0;
    }

    void highlightLine(@Nullable LyricLine lyricLine) {
        if (!Objects.equals(musicDetail, nowPlayingInfo.getCurrentlyPlayingMusicDetail())) {
            return;
        }
        pendingHighlightLine.set(lyricLine);
        if (highlightScheduled.compareAndSet(false, true)) {
            MuiModApi.postToUiThread(this::drainHighlight);
        }
    }

    private void drainHighlight() {
        highlightScheduled.set(false);
        applyHighlight(pendingHighlightLine.getAndSet(null));
    }

    private void applyHighlight(@Nullable LyricLine lyricLine) {
        if (lyricLine == null) {
            justHighlightedLyricLine = null;
            return;
        }
        LyricLineView target = lyricLines.get(lyricLine);
        if (target == null) return;
        target.emphasize();
        justHighlightedLyricLine = lyricLine;

        if (scrollStatus == ScrollStatus.MANUAL) {
            return;
        }
        scrollToLyric(target);
    }

    private void recenter(boolean useJump) {
        LyricLine targetLine = justHighlightedLyricLine;
        if (targetLine == null) return;
        // RECENTERING requires a valid target.
        LyricLineView target = lyricLines.get(targetLine);
        if (target == null) return;
        if (scrollStatus == ScrollStatus.RECENTER) return;
        scrollStatus = ScrollStatus.RECENTER;
        scrollFinished = false;
        if (useJump) {
            jumpToLyric(target);
        } else {
            scrollToLyric(target);
        }
    }

    private int contentViewportHeight() {
        return Math.max(0, getHeight() - getPaddingTop() - getPaddingBottom());
    }

    /** Distance from the content viewport's top where the highlighted line's top rests. */
    private int followAnchor() {
        return followAnchor(contentViewportHeight());
    }

    private int followAnchor(int viewportHeight) {
        return Math.round(viewportHeight * lyricFollowRatio) + lyricFollowOffset;
    }

    /** Same range {@link icyllis.modernui.widget.ScrollView#getScrollRange()} would allow. */
    @SuppressWarnings("JavadocReference")
    private int maxScrollY() {
        return Math.max(0, container.getHeight() - contentViewportHeight());
    }

    private int followScrollY(LyricLineView target) {
        return Math.clamp(target.getScrollPosition(this) - followAnchor(), 0, maxScrollY());
    }

    private void jumpToTop() {
        if (scrollSpring == null) return;
        resetStaggerState();
        scrollSpring.jumpTo(0f);
        scrollTo(0, 0);
        currentScrollPosition = 0;
        lastTargetScrollPosition = 0f;
        snapRows();
    }

    private void jumpToLyric(LyricLineView target) {
        if (target == null || scrollSpring == null) return;
        int scrollViewHeight = getHeight();
        if (scrollViewHeight <= 0) {
            post(() -> jumpToLyric(target));
            return;
        }
        int targetScrollY = followScrollY(target);

        resetStaggerState();
        scrollSpring.jumpTo(targetScrollY);
        scrollTo(0, targetScrollY);
        currentScrollPosition = targetScrollY;
        lastTargetScrollPosition = targetScrollY;
        snapRows();
    }

    private void scrollToLyric(LyricLineView target) {
        if (target == null || scrollSpring == null) return;
        int scrollViewHeight = getHeight();
        if (scrollViewHeight <= 0) {
            post(() -> scrollToLyric(target));
            return;
        }
        int targetScrollY = followScrollY(target);
        lastTargetScrollPosition = targetScrollY;

        long now = MuiModApi.getFrameTimeNanos();
        int targetIndex = lyricLineViewList.indexOf(target);
        int n = rows.size();

        calcDelays(targetIndex, justHighlightedLyricLine, targetScrollY);

        if (scrollStatus == ScrollStatus.IDLE || scrollStatus == ScrollStatus.RECENTER) {
            scrollStatus = ScrollStatus.FOLLOW_LYRICS;
        }
        // Preserve displacement and velocity across waves.
        long[] previousStartNanos = staggerStartNanos;
        float cumulativeBeforeRebase = cumulativeBaseOffset;
        float previousBase = baseOffsetAtRedirect;
        float compensationRate = scrollSpring.getVelocity() * SCROLL_DECOUPLE_FACTOR;

        staggerStarted = new boolean[n];
        staggerStartNanos = new long[n];
        for (int i = 0; i < n; i++) {
            float delay = delayMillis[Math.min(i, delayMillis.length - 1)];
            long start = now + (long) (delay * 1_000_000L);
            // An earlier pending deadline takes priority.
            if (previousStartNanos != null && i < previousStartNanos.length
                    && previousStartNanos[i] > now && previousStartNanos[i] < start) {
                start = previousStartNanos[i];
            }
            staggerStartNanos[i] = Math.max(start, now);
        }
        if (backwardWave) {
            for (int i = n - 2; i >= 0; i--) {
                if (staggerStartNanos[i] < staggerStartNanos[i + 1]) {
                    staggerStartNanos[i] = staggerStartNanos[i + 1];
                }
            }
        } else {
            for (int i = 1; i < n; i++) {
                if (staggerStartNanos[i] < staggerStartNanos[i - 1]) {
                    staggerStartNanos[i] = staggerStartNanos[i - 1];
                }
            }
        }
        for (int i = 0; i < n; i++) {
            RowWave row = rows.get(i);
            float progress = Math.clamp(row.getProgress(), 0f, 1f);
            float unreleased = cumulativeBeforeRebase - previousBase;
            row.rebase(unreleased * (1f - progress),
                    -compensationRate * progress - unreleased * row.getProgressVelocity(),
                    now);
            row.snapProgress(0f);
        }
        baseOffsetAtRedirect = cumulativeBaseOffset;
        staggeredActive = true;

        scrollSpring.setTarget(targetScrollY, now);
    }

    /** The stagger follows scroll direction. Offset and release start together. */
    private void calcDelays(int targetIndex, LyricLine highlighted, int targetScrollY) {
        int totalLines = lyricLineViewList.size();
        delayMillis = new float[totalLines];
        backwardWave = false;
        if (targetIndex < 0 || targetIndex >= totalLines) {
            return;
        }
        backwardWave = targetScrollY - Math.round(scrollSpring.getValue())
                < -dp(SCROLL_DIRECTION_SAFETY_DP);
        boolean inRecenter = scrollStatus == ScrollStatus.RECENTER;
        float lead = STAGGER_LEAD_MILLIS * durationFactor(highlighted) * (inRecenter ? 0.8f : 1f);
        for (int i = 0; i < totalLines; i++) {
            int along = backwardWave ? targetIndex - i : i - targetIndex;
            float step = along < 0 ? STAGGER_HEAD_STEP_MILLIS : STAGGER_TAIL_STEP_MILLIS;
            delayMillis[i] = Math.clamp(lead + along * step, 0f, MAX_DELAY_MILLIS);
        }
    }

    private void snapRows() {
        clearStaggerState();
        for (RowWave row : rows) {
            float offset = row.view.getTargetOffset(justHighlightedLyricLine);
            row.jumpTo(offset);
            row.view.setTranslationY(offset);
        }
    }

    /** Clearing the schedule preserves row positions and velocities. */
    private void clearStaggerState() {
        staggeredActive = false;
        delayMillis = null;
        staggerStarted = null;
        staggerStartNanos = null;
        backwardWave = false;
        cumulativeBaseOffset = 0f;
        baseOffsetAtRedirect = 0f;
        prevScrollValue = 0f;
        prevScrollInitialized = false;
    }

    private void checkManualScrolling() {
        if (scrollStatus == ScrollStatus.IDLE) {
            // Only touch drags enter manual mode.
            if (pointerDown) {
                markManual();
            }
        } else if (scrollStatus == ScrollStatus.MANUAL) {
            lastUserScrollTime = MuiModApi.getElapsedTime();
        }
    }

    private void markManual() {
        scrollStatus = ScrollStatus.MANUAL;
        clearStaggerState();
        lastUserStartScrollTime = MuiModApi.getElapsedTime();
        lastUserScrollTime = MuiModApi.getElapsedTime();
        removeCallbacks(autoRecenterRunnable);
        postDelayed(autoRecenterRunnable, AUTO_RECENTER_DELAY_MILLIS);
        if (scrollSpring != null) {
            scrollSpring.jumpTo(getScrollY());
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pointerDown = true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pointerDown = false;
        }
        if (action == MotionEvent.ACTION_DOWN
                && (scrollStatus == ScrollStatus.FOLLOW_LYRICS || scrollStatus == ScrollStatus.RECENTER)) {
            markManual();
        }
        return super.onTouchEvent(ev);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_SCROLL
                && (scrollStatus == ScrollStatus.IDLE
                || scrollStatus == ScrollStatus.FOLLOW_LYRICS
                || scrollStatus == ScrollStatus.RECENTER)) {
            markManual();
        }
        return super.onGenericMotionEvent(ev);
    }

    public int getRelativeTop(LyricLineView lyricLineView) {
        int top = 0;
        View current = lyricLineView;
        while (current != container && current != null) {
            top += current.getTop();
            current = (View) current.getParent();
        }
        return top;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopUpdateLoop();
        removeCallbacks(autoRecenterRunnable);
        nowPlayingInfo.getLyricLineUpdateListener().remove(lyricLineUpdateListener);
        for (LyricLineView view : lyricLineViewList) {
            view.releaseBlurSurfaces();
        }
        releaseFadeResources();
    }

    private void startUpdateLoop() {
        if (plainTextMode) {
            return;
        }
        if (!continueUpdate) {
            continueUpdate = true;
            scrollFinished = false;
            updateLoop();
        }
    }

    private void updateLoop() {
        try {
            Choreographer.getInstance().postFrameCallback((choreographer, frameTimeNanos) -> {
                if (continueUpdate) {
                    if (scrollStatus != ScrollStatus.MANUAL) {
                        float value = scrollSpring.update(frameTimeNanos);
                        int maxScroll = maxScrollY();
                        int scroll = Math.clamp((int) value, 0, maxScroll);
                        scrollTo(0, scroll);
                        container.setTranslationY((scroll - value) * 0.5f);
                        if (!scrollSpring.isSettled()) {
                            scrollFinished = false;
                        }
                        // Consecutive highlights can share a scroll target.
                        boolean atTarget = Math.abs(scrollSpring.getValue() - lastTargetScrollPosition) < 1f;
                        if (((!scrollSpring.isSettled() && !scrollFinished) || atTarget)
                                && (scrollStatus == ScrollStatus.FOLLOW_LYRICS || scrollStatus == ScrollStatus.RECENTER)) {
                            scrollFinished = true;
                            if (!staggeredActive) {
                                scrollStatus = ScrollStatus.IDLE;
                            } else {
                                staggeringEndListener = () -> {
                                    if (scrollStatus != ScrollStatus.MANUAL) {
                                        scrollStatus = ScrollStatus.IDLE;
                                    }
                                };
                            }
                        }
                    } else {
                        // Auto-follow resumes at the final drag position.
                        scrollSpring.jumpTo(getScrollY());
                    }
                    updateTranslations(frameTimeNanos);
                    updateBlur(frameTimeNanos);

                    invalidate();
                    updateLoop();
                }
            });
        } catch (Exception e) {
            if (!(e instanceof IllegalStateException) || !e.getMessage().contains("dead thread")) {
                logger.warn("Failed to register lyric animation updater for next frame", e);
            }
        }
    }

    private void stopUpdateLoop() {
        continueUpdate = false;
        resetStaggerState();
    }

    private void updateTranslations(long currentTimeNanos) {
        if (rows.isEmpty()) {
            return;
        }
        if (!staggeredActive) {
            // The next wave starts from the rendered offset.
            LyricLine targetLine = justHighlightedLyricLine;
            int count = Math.min(rows.size(), lyricLineViewList.size());
            for (int i = 0; i < count; i++) {
                RowWave row = rows.get(i);
                float targetOffset = row.view.getTargetOffset(targetLine);
                if (Math.abs(row.getTarget() - targetOffset) > 0.01f) {
                    row.retarget(targetOffset, currentTimeNanos);
                }
                row.update(currentTimeNanos);
                row.view.setTranslationY(row.getValue());
            }
            cumulativeBaseOffset = 0f;
            prevScrollInitialized = false;
            return;
        }

        float currentScrollValue = scrollSpring.getValue();
        float decouple = prevScrollInitialized
                ? (currentScrollValue - prevScrollValue) * SCROLL_DECOUPLE_FACTOR : 0f;
        prevScrollValue = currentScrollValue;
        prevScrollInitialized = true;

        // All rows share the accumulated parent displacement.
        boolean scrollSettled = scrollSpring.isSettled();
        if (!scrollSettled) {
            cumulativeBaseOffset += decouple;
        }
        float scrollCompensation = cumulativeBaseOffset - baseOffsetAtRedirect;

        boolean anyActive = false;
        int n = rows.size();
        for (int i = 0; i < n; i++) {
            RowWave row = rows.get(i);
            LyricLineView view = row.view;
            long startNanos = staggerStartNanos != null && i < staggerStartNanos.length
                    ? staggerStartNanos[i] : 0L;
            if (currentTimeNanos < startNanos) {
                anyActive = true;
            } else if (i < staggerStarted.length && !staggerStarted[i]) {
                row.retarget(view.getTargetOffset(justHighlightedLyricLine), currentTimeNanos);
                row.retargetProgress(1f, currentTimeNanos);
                staggerStarted[i] = true;
            }
            row.update(currentTimeNanos);
            float progress = Math.clamp(row.getProgress(), 0f, 1f);
            view.setTranslationY(row.getValue() + scrollCompensation * (1f - progress));
            if (!row.isSettled()) {
                anyActive = true;
            }
        }

        // The wave ends once both the scroll and row springs settle.
        if (!scrollSettled) {
            anyActive = true;
        }

        boolean wasActive = staggeredActive;
        staggeredActive = anyActive;
        if (wasActive && !anyActive) {
            clearStaggerState();
            Runnable listener = staggeringEndListener;
            staggeringEndListener = null;
            if (listener != null) {
                listener.run();
            }
        }
    }

    /** Manual scrolling clears defocus. */
    private void updateBlur(long nowNanos) {
        boolean blurEnabled = clientConfig.getEnableLyricBlur();
        boolean manual = scrollStatus == ScrollStatus.MANUAL;
        int referenceIndex = resolveBlurReferenceIndex();
        float maxRadius = dp(MAX_BLUR_DP);
        int scrollY = getScrollY();
        int viewportBottom = scrollY + getHeight();
        // Only visible rows animate blur.
        int margin = dp(160);
        int count = lyricLineViewList.size();
        for (int i = 0; i < count; i++) {
            LyricLineView view = lyricLineViewList.get(i);
            int top = getRelativeTop(view);
            int bottom = top + view.getHeight();
            boolean visible = view.getHeight() > 0
                    && bottom >= scrollY - margin
                    && top <= viewportBottom + margin;
            if (visible) {
                view.clearBlurIdleClock();
            } else {
                view.releaseBlurTargetsWhenIdle(nowNanos, BLUR_IDLE_RELEASE_NANOS);
            }
            boolean blurred = visible && blurEnabled && !manual && referenceIndex >= 0
                    && view.isBlurEligible();
            view.setBlurPipelineEnabled(blurred);
            boolean bloom = visible && referenceIndex >= 0 && i == referenceIndex
                    && view.isBloomEligible();
            view.setBloomPipelineEnabled(bloom);
            if (blurred) {
                float target = LineBlurRenderer.radiusForDistance(Math.abs(i - referenceIndex), maxRadius);
                view.setBlurTarget(target, nowNanos);
                if (view.isBlurInitialized()) {
                    view.updateBlur(nowNanos);
                } else {
                    view.snapBlur();
                    view.markBlurInitialized();
                }
            } else {
                view.setBlurTarget(0f, nowNanos);
                view.snapBlur();
            }
        }
    }

    /**
     * The row the blur is focused on: the currently highlighted line, else the last highlighted
     * line, else the first row - so the lyrics start defocused downward before the first line.
     */
    private int resolveBlurReferenceIndex() {
        int index = indexOfLyricView(nowPlayingInfo.getCurrentLyricLine());
        if (index >= 0) {
            return index;
        }
        index = indexOfLyricView(justHighlightedLyricLine);
        if (index >= 0) {
            return index;
        }
        return lyricLineViewList.isEmpty() ? -1 : 0;
    }

    private int indexOfLyricView(@Nullable LyricLine line) {
        if (line == null) {
            return -1;
        }
        LyricLineView view = lyricLines.get(line);
        return view == null ? -1 : lyricLineViewList.indexOf(view);
    }

    @Override
    public void draw(@NotNull Canvas canvas) {
        if (fadeEdgesEnabled && needsFadeBands()) {
            if (!fadeIsolationDisabled && canvas instanceof ArcCanvas arc
                    && renderFadeIsolated(arc)) {
                return;
            }
            // The two bands cover the whole viewport, so a direct DST_OUT would erase everything
            // painted underneath this view (the faded edges then show the raw screen).
            suppressFade = true;
            try {
                super.draw(canvas);
            } finally {
                suppressFade = false;
            }
            return;
        }
        super.draw(canvas);
    }

    private boolean needsFadeBands() {
        if (fadeEdgeMaxStrength <= 0f) {
            return false;
        }
        int height = getHeight();
        return getWidth() > 0 && height > 0 && container.getHeight() > height
                && !fadeBandsHidden();
    }

    /** Isolate the edge fade from the parent canvas. */
    private boolean renderFadeIsolated(@NotNull ArcCanvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (!fadeTarget.ensure(width, height) && !fadeTarget.isReady()) {
            logFadeFallback("offscreen target", width, height);
            return false;
        }
        try {
            Image snapshot = fadeTarget.renderSnapshot(-getScrollX(), -getScrollY(),
                    super::draw);
            replaceFadeSnapshot(snapshot);
            if (fadeSnapshot == null) {
                logFadeFallback("snapshot", width, height);
                return false;
            }
            fadeFallbackLogged = false;
            if (loggedFadeWidth != width || loggedFadeHeight != height) {
                loggedFadeWidth = width;
                loggedFadeHeight = height;
                if (logger == null) {
                    logger = MusicHud.getLogger(StaggeredLyricScrollView.class);
                }
                logger.debug("Lyric fade isolated at {}x{}, scroll=({}, {}), snapshot={}x{}",
                        width, height, getScrollX(), getScrollY(),
                        fadeSnapshot.getWidth(), fadeSnapshot.getHeight());
            }

            int scrollX = getScrollX();
            int scrollY = getScrollY();
            var nativeCanvas = canvas.getCanvas();
            nativeCanvas.save();
            nativeCanvas.drawImageRect(fadeSnapshot,
                    new Rect2f(0, 0, width, height),
                    new Rect2f(scrollX, scrollY, scrollX + width, scrollY + height),
                    SamplingOptions.LINEAR, null,
                    icyllis.arc3d.sketch.Canvas.SRC_RECT_CONSTRAINT_FAST);
            nativeCanvas.restore();
            return true;
        } catch (Throwable failure) {
            fadeIsolationDisabled = true;
            releaseFadeResources();
            if (logger == null) {
                logger = MusicHud.getLogger(StaggeredLyricScrollView.class);
            }
            logger.error("Disabling lyric fade isolation after an error", failure);
            return false;
        }
    }

    private void replaceFadeSnapshot(@Nullable Image image) {
        if (fadeSnapshot == image) {
            return;
        }
        if (fadeSnapshot != null) {
            fadeSnapshot.unref();
        }
        fadeSnapshot = image;
    }

    private void releaseFadeResources() {
        replaceFadeSnapshot(null);
        fadeTarget.close();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        canvas.save();
        canvas.concat(SUBPIXEL_MATRIX);
        // Record all blur sources before compositing.
        int padding = blurPaddingPx();
        for (LyricLineView lyricLineView : lyricLineViewList) {
            lyricLineView.prepareBlurSource(padding);
            lyricLineView.prepareBloomSource(padding);
        }
        MidFrameCommit.commitIfPending(BlurRecordingContext.get());
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    private int blurPaddingPx() {
        return Math.max(dp(1), Math.max(
                LineBlurRenderer.maxPaddingFor(dp(MAX_BLUR_DP)),
                LineBlurRenderer.maxPaddingFor(dp(LyricLineView.BLOOM_DP))));
    }

    @Override
    public void onDrawForeground(@NotNull Canvas canvas) {
        super.onDrawForeground(canvas);
        if (fadeEdgesEnabled && !suppressFade) {
            drawFadeEdges(canvas);
        }
    }

    private void logFadeFallback(String stage, int width, int height) {
        if (fadeFallbackLogged) {
            return;
        }
        fadeFallbackLogged = true;
        if (logger == null) {
            logger = MusicHud.getLogger(StaggeredLyricScrollView.class);
        }
        logger.warn("Lyric edge fade disabled: no isolated {} ({}x{})", stage, width, height);
    }

    private void drawFadeEdges(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        if (container.getHeight() <= height) return;

        int anchor = Math.clamp(followAnchor(), 0, height);
        int manualInset = Math.clamp(manualScrollFadeOffset, 0, height / 2);
        float weight = fadeAutoWeight();
        int topFadeHeight = Math.round(manualInset + (anchor - manualInset) * weight);
        int bottomFadeHeight = Math.round(manualInset + ((height - anchor) - manualInset) * weight);
        if (topFadeHeight <= 0 && bottomFadeHeight <= 0) return;

        int maxScroll = maxScrollY();
        int scrollY = getScrollY();

        updateFadeGradients(topFadeHeight, bottomFadeHeight);

        fadeEdgePaint.setBlendMode(BlendMode.DST_OUT);

        if (scrollY > 0 && topFadeHeight > 0) {
            float strength = Math.min(1f, scrollY / (float) topFadeHeight);
            fadeEdgePaint.setShader(topFadeGradient);
            fadeEdgePaint.setAlpha((int) (255 * strength));
            canvas.save();
            canvas.translate(0, scrollY);
            canvas.drawRect(0, 0, width, topFadeHeight, fadeEdgePaint);
            canvas.restore();
        }

        if (scrollY < maxScroll && bottomFadeHeight > 0) {
            float strength = Math.min(1f, (maxScroll - scrollY) / (float) bottomFadeHeight);
            fadeEdgePaint.setShader(bottomFadeGradient);
            fadeEdgePaint.setAlpha((int) (255 * strength));
            canvas.save();
            canvas.translate(0, scrollY + height - bottomFadeHeight);
            canvas.drawRect(0, 0, width, bottomFadeHeight, fadeEdgePaint);
            canvas.restore();
        }

        fadeEdgePaint.setBlendMode(null);
    }

    /** 1 = anchor-based fade (auto), 0 = manual-scroll fade. */
    private float fadeAutoWeight() {
        if (plainTextMode) {
            return 0f;
        }
        long elapsed = MuiModApi.getElapsedTime();
        if (scrollStatus == ScrollStatus.MANUAL) {
            long sinceStart = elapsed - lastUserStartScrollTime;
            return 1f - Math.clamp((float) sinceStart / MANUAL_SCROLL_FADE_DURATION, 0f, 1f);
        }
        long sinceIdle = elapsed - lastUserScrollTime - AUTO_RECENTER_DELAY_MILLIS;
        return Math.clamp((float) sinceIdle / MANUAL_SCROLL_FADE_DURATION, 0f, 1f);
    }

    private boolean fadeBandsHidden() {
        return manualScrollFadeOffset <= 0 && fadeAutoWeight() <= 0f;
    }

    private void updateFadeGradients(int topFadeHeight, int bottomFadeHeight) {
        if (topFadeHeight == cachedTopFadeHeight && bottomFadeHeight == cachedBottomFadeHeight
                && fadeEdgeMaxStrength == cachedFadeStrength
                && topFadeGradient != null && bottomFadeGradient != null) {
            return;
        }
        cachedTopFadeHeight = topFadeHeight;
        cachedBottomFadeHeight = bottomFadeHeight;
        cachedFadeStrength = fadeEdgeMaxStrength;
        int maxAlpha = (int) (255 * Math.clamp(fadeEdgeMaxStrength, 0, 1));
        int opaqueColor = (maxAlpha << 24) | 0x00FFFFFF;
        if (topFadeHeight > 0) {
            topFadeGradient = new LinearGradient(0, 0, 0, topFadeHeight,
                    opaqueColor, 0x00000000, Shader.TileMode.CLAMP, null);
        }
        if (bottomFadeHeight > 0) {
            bottomFadeGradient = new LinearGradient(0, 0, 0, bottomFadeHeight,
                    0x00000000, opaqueColor, Shader.TileMode.CLAMP, null);
        }
    }

    @Override
    public void requestLayout() {
        super.requestLayout();
        if (lyricLines != null) {
            lyricLines.forEach((l, lv) -> lv.requestLayout());
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        // An unspecified height makes the viewport content-sized, so the anchor-driven spacer would feed back into it.
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            return;
        }
        int viewport = Math.max(0, getMeasuredHeight() - getPaddingTop() - getPaddingBottom());
        if (viewport > 0 && updateFollowSpacers(viewport)) {
            container.forceLayout();
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    private boolean updateFollowSpacers(int viewport) {
        if (topSpacer == null || bottomSpacer == null
                || topSpacer.getParent() != container || bottomSpacer.getParent() != container) {
            return false;
        }
        int anchor = Math.clamp(followAnchor(viewport), 0, viewport);
        int lastRowHeight = lyricLineViewList.isEmpty() ? 0
                : lyricLineViewList.getLast().getMeasuredHeight();
        boolean changed = applySpacerHeight(topSpacer, anchor);
        changed |= applySpacerHeight(bottomSpacer, Math.max(0, viewport - anchor - lastRowHeight));
        return changed;
    }

    private static boolean applySpacerHeight(View spacer, int height) {
        ViewGroup.LayoutParams lp = spacer.getLayoutParams();
        if (lp.height == height) {
            return false;
        }
        lp.height = height;
        return true;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (pendingResyncToCurrent) {
            pendingResyncToCurrent = false;
            post(this::resyncToCurrentLyric);
        }
    }

    public void refreshLinesStyle() {
        if (plainTextView != null) {
            plainTextView.setTextSize(plainLyricSize);
        }
        lyricLineViewList.forEach(LyricLineView::refreshSubLyricLine);
        post(() -> recenter(true));
    }

    public void reinitialize() {
        if (container == null || lyricLineViewList.isEmpty()) {
            return;
        }
        // Hidden layout changes invalidate cached blur sources.
        lyricLineViewList.forEach(LyricLineView::invalidateBlur);
        resetStaggerState();
        scrollStatus = ScrollStatus.IDLE;
        post(() -> {
            requestLayout();
            post(this::resyncToCurrentLyric);
        });
    }

    public void suspendLyricFollowingAndHide() {
        stopUpdateLoop();
        removeCallbacks(autoRecenterRunnable);
        resetStaggerState();
        scrollStatus = ScrollStatus.IDLE;
    }

    private void resetStaggerState() {
        staggeringEndListener = null;
        clearStaggerState();
        if (scrollSpring != null) {
            // A forced jump updates both the spring and the scroll mirror.
            currentScrollPosition = getScrollY();
            scrollSpring.jumpTo(currentScrollPosition);
        }
    }

    enum ScrollStatus {
        IDLE, MANUAL, RECENTER, FOLLOW_LYRICS
    }

    /**
     * One lyric row's animation state: an absolute {@link SpringValue} driving the rendered
     * translationY (offset plus any baked scroll residual), and a normalized progress spring that
     * releases the current wave's decoupling. Both are retargeted with
     * {@link SpringValue#setTarget}, so a rapid switch keeps the running value and velocity instead
     * of resetting the animation. The row knows nothing about delays - the scroll view schedules
     * every retarget.
     */
    private static final class RowWave {
        final LyricLineView view;
        final SpringValue spring;
        final SpringValue progress;

        RowWave(LyricLineView view) {
            this.view = view;
            this.spring = new SpringValue((float) ROW_RESPONSE_MILLIS / 1000, ROW_DAMPING);
            this.progress = new SpringValue((float) ROW_RESPONSE_MILLIS / 1000, ROW_DAMPING);
        }

        void retarget(float target, long nowNanos) {
            spring.setTarget(target, nowNanos);
        }

        void retargetProgress(float target, long nowNanos) {
            progress.setTarget(target, nowNanos);
        }

        /**
         * Snap the release factor. Callers must pass the matching velocity correction to {@link
         * #rebase} first, otherwise the rendered velocity would jump.
         */
        void snapProgress(float value) {
            progress.jumpTo(value);
        }

        /**
         * Bake an unreleased displacement (and the velocity carried by the progress term) into the
         * base spring, preserving the rendered position and its velocity across a wave rebase.
         */
        void rebase(float displacement, float velocityDelta, long nowNanos) {
            spring.set(spring.getValue() + displacement,
                    spring.getVelocity() + velocityDelta,
                    spring.getTarget() + displacement, nowNanos);
        }

        void update(long nowNanos) {
            spring.update(nowNanos);
            progress.update(nowNanos);
        }

        boolean isSettled() {
            return spring.isSettled() && progress.isSettled();
        }

        void jumpTo(float value) {
            spring.jumpTo(value);
            progress.jumpTo(1f);
        }

        float getValue() {
            return spring.getValue();
        }

        float getTarget() {
            return spring.getTarget();
        }

        float getProgress() {
            return progress.getValue();
        }

        float getProgressVelocity() {
            return progress.getVelocity();
        }
    }
}
