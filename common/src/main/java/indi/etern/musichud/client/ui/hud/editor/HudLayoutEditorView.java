package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.animation.ValueAnimator;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.ColorDrawable;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.text.Editable;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextWatcher;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.KeyEvent;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewParent;
import icyllis.modernui.widget.*;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.components.buttons.ToggleIconButton;
import indi.etern.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.etern.musichud.client.ui.hud.layout.*;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.layouts.FlexWrapLayout;
import indi.etern.musichud.client.ui.render.FluidBackgroundSettings;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.ui.screen.HudPreviewHost;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.HudRootPlacement;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.SpringInterpolator;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.interfaces.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static indi.etern.musichud.client.ui.hud.editor.InspectorControls.title;

/** Minimal layout editor: floating tree / inspector rails over a live HUD canvas. */
public final class HudLayoutEditorView extends FrameLayout implements HudPreviewHost {
    private static final float MIN_VIEW_SCALE = 0.1f;
    private static final float MAX_VIEW_SCALE = 6f;
    /** Fit leaves ~10% margin per canvas axis: the HUD may use at most 80% of each dimension. */
    private static final float FIT_FILL = 0.8f;
    private static final float FIT_PADDING_GUI = 4f;
    private static final float PAN_KEEP_VISIBLE_GUI = 40f;
    private static final long TRANSITION_MS = 250;
    private static final long HISTORY_MERGE_MS = 800;
    private static final int HISTORY_LIMIT = 100;
    private static final String LANG = MusicHud.MOD_ID + ".config.layout.editor.";
    private static final String ICON_DIR = "/assets/music_hud/textures/gui/icons/";
    private static final int TREE_INDENT_DP = 10;
    private static final int TREE_DRAG_SLOP_DP = 4;
    private static final int TREE_EDGE_DP = 4;
    private static final int TREE_CONTENT_BOTTOM_DP = 48;
    private static final int TREE_MARGIN_DP = 4;
    private static final long TREE_SHIFT_MS = 180L;
    private static final long TREE_SETTLE_MS = 260L;
    private static final SpringInterpolator TREE_SHIFT_SPRING =
            new SpringInterpolator(0.22f, 0.9f, 0f, TREE_SHIFT_MS / 1000f);
    private static final SpringInterpolator TREE_SETTLE_SPRING =
            new SpringInterpolator(0.32f, 0.9f, 0f, TREE_SETTLE_MS / 1000f);

    private static final java.util.function.Predicate<InspectorTarget> SHOW_ALWAYS = target -> true;
    private static final java.util.function.Predicate<InspectorTarget> SHOW_BOX =
            InspectorTarget::box;
    private static final java.util.function.Predicate<InspectorTarget> SHOW_TEXT =
            InspectorTarget::text;
    private static final java.util.function.Predicate<InspectorTarget> SHOW_FONT =
            target -> target.text() || target.lyrics();
    private static final java.util.function.Predicate<InspectorTarget> SHOW_LYRICS =
            InspectorTarget::lyrics;
    private static final java.util.function.Predicate<InspectorTarget> SHOW_BACKGROUND =
            target -> target.box() && target.backgroundAllowed();
    private static final java.util.function.Predicate<InspectorTarget> SHOW_BACKGROUND_PARAMS =
            InspectorTarget::backgroundOn;

    private record HistoryEntry(HudLayoutDocument document, String selectedId) {
    }

    private record TreeRow(String id, int depth, String parentId, int indexInParent,
                           boolean box, int childCount, float baseAlpha, LinearLayout row,
                           TextView label, String marginOwnerId) {
    }

    /** One planned tree row before the diff is applied to the live child list. */
    private record RowSpec(String id, int depth, String parentId, int indexInParent, boolean box,
                           int childCount, float baseAlpha, String marginOwnerId) {
    }

    private record RowGeometry(float top, float left, float height) {
    }

    /** What the inspected node allows; drives which of the persistent fields are visible. */
    private record InspectorTarget(boolean box, HudElementKind kind,
                                   boolean backgroundAllowed, boolean backgroundOn) {
        boolean text() {
            return !box && kind != null && kind.isText();
        }

        boolean lyrics() {
            return !box && kind == HudElementKind.LYRICS;
        }
    }

    private record InspectorRow(View view,
                                java.util.function.Predicate<InspectorTarget> visible,
                                Runnable refresh) {
    }

    private static final class InspectorSection {
        final TextView header;
        final java.util.function.Predicate<InspectorTarget> visible;
        final List<InspectorRow> rows = new ArrayList<>();

        InspectorSection(TextView header,
                         java.util.function.Predicate<InspectorTarget> visible) {
            this.header = header;
            this.visible = visible;
        }
    }

    private enum DropZone {
        BEFORE, INTO, AFTER
    }

    private static final class TreeDrag {
        final TreeRow dragged;
        final int startFlat;
        /** Last flat row of the dragged subtree, so the block moves as one unit. */
        final int endFlat;
        final float blockHeight;
        /** Pointer position in content coordinates when the drag started. */
        final float startContentY;
        /** Raw Y of the tree content top; shifts when the rail auto-scrolls. */
        float contentTopRaw;
        TreeRow hover;
        DropZone zone = DropZone.BEFORE;
        String parentId;
        int index = -1;
        int targetDepth;

        TreeDrag(TreeRow dragged, int startFlat, int endFlat, float contentTopRaw,
                 float blockHeight, float startContentY) {
            this.dragged = dragged;
            this.startFlat = startFlat;
            this.endFlat = endFlat;
            this.contentTopRaw = contentTopRaw;
            this.blockHeight = blockHeight;
            this.startContentY = startContentY;
            this.targetDepth = dragged.depth();
        }
    }

    private final HudScene scene;
    private final Runnable onExit;
    private final HudEditorPanelHost host;
    private final InsetBackgroundFactory ghostBackground;
    private final LayoutCanvasOverlay canvas;
    private final LinearLayout structureContent;
    private final View undoButton;
    private final View redoButton;
    private final LinearLayout treeToolbar;
    private final View wrapRowChip;
    private final View wrapColChip;
    private final View deleteChip;
    private final LinearLayout treeContent;
    private final LinearLayout unusedSection;
    private final FlexWrapLayout unusedBar;
    private final TextView structureError;
    private final LinearLayout inspectorContent;
    private final TextView scaleLabel;
    private TextView currentStateView;
    private TextView measuredWidthLabel;
    private TextView measuredHeightLabel;
    private int lastWidthTenths = -1;
    private int lastHeightTenths = -1;
    private final List<InspectorRow> inspectorHeadRows = new ArrayList<>();
    private final List<InspectorSection> inspectorSections = new ArrayList<>();
    private InspectorSection currentSection;
    private boolean inspectorBuilt;
    private boolean inspectorUpdating;
    private String inspectorIdBound;
    private EditText inspectorFontSizeField;
    private final List<TreeRow> treeRows = new ArrayList<>();
    private final Map<String, LinearLayout> rowViews = new HashMap<>();
    private final List<ObjectAnimator> treeShiftAnimators = new ArrayList<>();
    private LayoutTransition treeTransition;
    private int treeTransitionGeneration;
    private Map<String, RowGeometry> pendingSettle;
    private AnimatorSet treeSettleAnimator;
    private TreeDrag activeDrag;
    private boolean dragScrollLooping;
    private float dragRawY;
    private final Deque<HistoryEntry> undoStack = new ArrayDeque<>();
    private final Deque<HistoryEntry> redoStack = new ArrayDeque<>();

    private final RectF canvasGui = new RectF();
    private HudScene.EditorSnapshot snapshot;
    private HudLayoutDocument draft;
    private String selectedId;
    private List<LayoutIssue> validationErrors = List.of();
    private String lastMergeKey;
    private long lastMergeAt;
    private ValueAnimator transition;
    private boolean enterRequested;
    private boolean entered;
    private boolean snapshotLooping;
    private float appliedMultiplier = 1f;
    private float viewLeft = Float.NaN;
    private float viewTop = Float.NaN;
    private boolean released;
    private int primeAttempts;

    public HudLayoutEditorView(Context context, HudScene scene, Runnable onExit,
                               HudEditorPanelHost host) {
        super(context);
        this.scene = scene;
        this.onExit = onExit;
        this.host = host;

        canvas = new LayoutCanvasOverlay(context);
        canvas.setSelectionListener(this::select);
        canvas.setViewportListener(new LayoutCanvasOverlay.ViewportListener() {
            @Override
            public void onPan(float dxGui, float dyGui) {
                panBy(dxGui, dyGui);
            }

            @Override
            public void onZoom(float notches, float anchorXGui, float anchorYGui) {
                zoomAt(notches, anchorXGui, anchorYGui);
            }
        });
        addView(canvas, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        ghostBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(dp(1))
                .cornerRadius(dp(12))
                .build();

        structureContent = host.structureContainer();
        LinearLayout header = toolbarRow();
        header.addView(toolButton("arrow_left", "back", () -> post(this::close)),
                new LinearLayout.LayoutParams(dp(30), dp(32)));
        TextView title = new TextView(context);
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(I18n.get(LANG + "structure"));
        title.setPadding(dp(4), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

        addZoomButton(header, "−", 1f / 1.25f);
        scaleLabel = new TextView(context);
        scaleLabel.setTextSize(Theme.TEXT_SIZE_NORMAL);
        scaleLabel.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        scaleLabel.setGravity(Gravity.CENTER);
        header.addView(scaleLabel, new LinearLayout.LayoutParams(dp(52), dp(32)));
        addZoomButton(header, "+", 1.25f);

        treeToolbar = toolbarRow();
        undoButton = addTool("undo_2", "undo", this::undo);
        redoButton = addTool("redo_2", "redo", this::redo);
        addToolDivider();
        addTool("layout_arrow_right", "addRow", () -> addBox(FlexDirection.ROW));
        addTool("layout_arrow_down", "addCol", () -> addBox(FlexDirection.COLUMN));
        addTool("type", "addText", () -> applyEdit(insertAtSelection(newText())));
        addToolDivider();
        wrapRowChip = addTool("layout_arrow_right", "wrapRow", () -> wrapSelection(FlexDirection.ROW));
        wrapColChip = addTool("layout_arrow_down", "wrapCol", () -> wrapSelection(FlexDirection.COLUMN));
        addToolDivider();
        deleteChip = addTool("trash_2", "delete", this::deleteSelection);
        updateHistoryButtons();
        updateToolbarSelection();

        treeContent = new LinearLayout(context);
        treeContent.setOrientation(LinearLayout.VERTICAL);
        treeContent.setPadding(0, 0, 0, dp(TREE_CONTENT_BOTTOM_DP));
        // The bottom padding is drop room: a row dragged past the last element must stay visible.
        treeContent.setClipToPadding(false);
        LayoutTransition treeTransition = new LayoutTransition();
        treeTransition.enableTransitionType(LayoutTransition.CHANGING);
        treeTransition.disableTransitionType(LayoutTransition.APPEARING);
        treeTransition.disableTransitionType(LayoutTransition.DISAPPEARING);
        treeTransition.disableTransitionType(LayoutTransition.CHANGE_APPEARING);
        treeTransition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
        this.treeTransition = treeTransition;
        treeContent.setLayoutTransition(treeTransition);
        structureContent.addView(treeContent, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        unusedSection = new LinearLayout(context);
        unusedSection.setOrientation(LinearLayout.VERTICAL);
        unusedSection.setVisibility(View.GONE);
        unusedSection.addView(labelView(I18n.get(LANG + "unused")),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        unusedBar = new FlexWrapLayout(context);
        unusedBar.setLineGravity(Gravity.TOP);
        unusedBar.setAnimationsEnabled(false);
        unusedSection.addView(unusedBar, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams unusedParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        unusedParams.setMargins(0, dp(6), 0, 0);
        structureContent.addView(unusedSection, unusedParams);

        structureError = new TextView(context);
        structureError.setTextSize(Theme.TEXT_SIZE_NORMAL);
        structureError.setTextColor(Theme.ERROR_TEXT_COLOR);
        structureError.setVisibility(View.GONE);
        LinearLayout.LayoutParams errorParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        errorParams.setMargins(0, dp(6), 0, 0);
        structureContent.addView(structureError, errorParams);

        inspectorContent = host.inspectorContainer();
        addPanelTitle(inspectorContent, ".config.layout.editor.inspector");

        scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", 1f));
    }

    private void addPanelTitle(LinearLayout parent, String titleKey) {
        TextView title = new TextView(getContext());
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(I18n.get(MusicHud.MOD_ID + titleKey));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(6));
        parent.addView(title, params);
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        float scale = guiScale();
        RectF canvasRect = scale > 0 ? host.canvasRectGui(scale) : null;
        if (canvasRect != null && canvasRect.width() > 0 && canvasRect.height() > 0) {
            canvasGui.set(canvasRect);
        }
        if (entered && transition == null && snapshot != null && snapshot.hudRect() != null
                && Float.isFinite(viewLeft) && Float.isFinite(viewTop)) {
            float clampedLeft = clampViewLeft(viewLeft);
            float clampedTop = clampViewTop(viewTop);
            if (clampedLeft != viewLeft || clampedTop != viewTop) {
                viewLeft = clampedLeft;
                viewTop = clampedTop;
                scene.setPreviewPlacement(clampedLeft, clampedTop);
            }
        }
        if (!enterRequested && canvasGui.width() > 0 && canvasGui.height() > 0) {
            enterRequested = true;
            scheduleEnter();
        }
    }

    /** Retries until the scene and the canvas are both ready, then animates in. */
    private void scheduleEnter() {
        if (entered || released) {
            return;
        }
        postOnAnimation(() -> {
            if (entered || released) {
                return;
            }
            if (!enter()) {
                scheduleEnter();
            }
        });
    }

    @Override
    public boolean ownsHudPreview() {
        return true;
    }

    @Override
    public RectF previewCanvasGui() {
        return canvasGui.width() > 0 && canvasGui.height() > 0 ? canvasGui : null;
    }

    /** Drops the preview immediately; used when the whole screen is going away. */
    public void cancel() {
        release();
    }

    /** Builds the tree and inspector before the first layout so the rails keep one height. */
    public void prime() {
        if (released || primeAttempts > 120) {
            return;
        }
        primeAttempts++;
        if (!isAttachedToWindow() || scene.editorSnapshot() == null) {
            post(this::prime);
            return;
        }
        refreshSnapshot();
    }

    /** Animated exit; {@code onExit} runs once the HUD is back at its configured placement. */
    public void close() {
        if (released) {
            return;
        }
        saveDraft();
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        if (!entered || current == null || current.hudRect() == null) {
            release();
            onExit.run();
            return;
        }
        ClientConfig config = ClientConfig.getInstance();
        float scale = current.document().scale();
        float naturalWidth = current.hudRect().width() / (scale * appliedMultiplier);
        float naturalHeight = current.hudRect().height() / (scale * appliedMultiplier);
        RectF target = HudRootPlacement.computeGuiRect(
                guiWidth(), guiHeight(),
                HorizontalAlign.valueOf(config.getHudHorizontalPosition()),
                VerticalAlign.valueOf(config.getHudVerticalPosition()),
                config.getHudOffsetX(), config.getHudOffsetY(),
                Math.round(naturalWidth * scale), Math.round(naturalHeight * scale));
        animate(appliedMultiplier, 1f,
                current.hudRect().left, current.hudRect().top,
                target.left, target.top,
                () -> {
                    release();
                    onExit.run();
                });
    }

    private boolean enter() {
        if (released) {
            return true;
        }
        HudScene.EditorSnapshot current = scene.editorSnapshot();
        if (current == null || current.hudRect() == null || previewCanvasGui() == null) {
            return false;
        }
        HudScene.DesignSize design = scene.editorDesignSize();
        if (design.width() <= 0 || design.height() <= 0) {
            return false;
        }
        entered = true;
        float fit = fitMultiplier(design.width(), design.height());
        float targetWidth = design.width() * fit;
        float targetHeight = design.height() * fit;
        float targetLeft = canvasGui.left + (canvasGui.width() - targetWidth) / 2f;
        float targetTop = canvasGui.top + (canvasGui.height() - targetHeight) / 2f;
        animate(1f, fit, current.hudRect().left, current.hudRect().top, targetLeft, targetTop,
                null);
        return true;
    }

    private void animate(float fromMultiplier, float toMultiplier,
                         float fromLeft, float fromTop, float toLeft, float toTop,
                         Runnable end) {
        if (transition != null) {
            transition.cancel();
        }
        transition = ValueAnimator.ofFloat(0f, 1f);
        transition.setDuration(TRANSITION_MS);
        transition.setInterpolator(Easing.EASE_IN_OUT_CUBIC);
        transition.addUpdateListener(animator -> {
            float t = animator.getAnimatedFraction();
            if (!Float.isFinite(t)) {
                t = 1f;
            }
            float multiplier = fromMultiplier + (toMultiplier - fromMultiplier) * t;
            float left = fromLeft + (toLeft - fromLeft) * t;
            float top = fromTop + (toTop - fromTop) * t;
            appliedMultiplier = multiplier;
            viewLeft = left;
            viewTop = top;
            scene.setPreviewView(multiplier, left, top);
            scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", multiplier));
            HudScene.EditorSnapshot current = scene.editorSnapshot();
            snapshot = current;
            canvas.setSnapshot(current);
        });
        ValueAnimator running = transition;
        transition.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animator) {
                if (transition == running) {
                    transition = null;
                }
                // Land exactly on the target even if the animator was cancelled or stalled.
                appliedMultiplier = toMultiplier;
                viewLeft = toLeft;
                viewTop = toTop;
                scene.setPreviewView(toMultiplier, toLeft, toTop);
                scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", toMultiplier));
                if (end != null) {
                    end.run();
                }
            }
        });
        transition.start();
        postDelayed(() -> {
            if (transition == running) {
                running.cancel();
            }
        }, TRANSITION_MS + 400);
    }

    /** Fit scale that keeps the whole HUD inside both canvas axes, using at most {@link #FIT_FILL}. */
    private float fitMultiplier(float naturalWidth, float naturalHeight) {
        float width = Math.max(1f, canvasGui.width() * FIT_FILL - 2f * FIT_PADDING_GUI);
        float height = Math.max(1f, canvasGui.height() * FIT_FILL - 2f * FIT_PADDING_GUI);
        return Math.clamp(Math.min(width / Math.max(1e-3f, naturalWidth),
                height / Math.max(1e-3f, naturalHeight)), MIN_VIEW_SCALE, MAX_VIEW_SCALE);
    }

    private void zoomByButton(float factor) {
        if (transition != null) {
            return;
        }
        applyZoom(appliedMultiplier * factor,
                canvasGui.left + canvasGui.width() / 2f,
                canvasGui.top + canvasGui.height() / 2f);
    }

    /** {@code notches} follows the wheel sign; one notch is a 1.25x step. */
    private void zoomAt(float notches, float anchorXGui, float anchorYGui) {
        if (transition != null || notches == 0f || !Float.isFinite(notches)) {
            return;
        }
        applyZoom(appliedMultiplier * (float) Math.pow(1.25, notches), anchorXGui, anchorYGui);
    }

    private void applyZoom(float requested, float anchorX, float anchorY) {
        if (!Float.isFinite(viewLeft) || !Float.isFinite(viewTop)) {
            return;
        }
        float target = Math.clamp(requested, MIN_VIEW_SCALE, MAX_VIEW_SCALE);
        if (Math.abs(target - appliedMultiplier) < 1e-4f) {
            return;
        }
        float ratio = target / appliedMultiplier;
        float left = anchorX - (anchorX - viewLeft) * ratio;
        float top = anchorY - (anchorY - viewTop) * ratio;
        appliedMultiplier = target;
        scene.setPreviewView(target, left, top);
        snapshot = scene.editorSnapshot();
        viewLeft = clampViewLeft(left);
        viewTop = clampViewTop(top);
        scene.setPreviewPlacement(viewLeft, viewTop);
        updateScaleLabel();
        if (snapshot != null) {
            canvas.setSnapshot(snapshot);
        }
    }

    private void panBy(float dxGui, float dyGui) {
        if (transition != null || !Float.isFinite(viewLeft) || !Float.isFinite(viewTop)) {
            return;
        }
        float left = clampViewLeft(viewLeft + dxGui);
        float top = clampViewTop(viewTop + dyGui);
        if (left == viewLeft && top == viewTop) {
            return;
        }
        viewLeft = left;
        viewTop = top;
        scene.setPreviewPlacement(left, top);
    }

    private float clampViewLeft(float value) {
        float hudWidth = snapshot == null || snapshot.hudRect() == null
                ? 0f : snapshot.hudRect().width();
        float min = canvasGui.left - hudWidth + PAN_KEEP_VISIBLE_GUI;
        float max = canvasGui.right - PAN_KEEP_VISIBLE_GUI;
        if (min > max) {
            return (canvasGui.left + canvasGui.right - hudWidth) / 2f;
        }
        return Math.clamp(value, min, max);
    }

    private float clampViewTop(float value) {
        float hudHeight = snapshot == null || snapshot.hudRect() == null
                ? 0f : snapshot.hudRect().height();
        float min = canvasGui.top - hudHeight + PAN_KEEP_VISIBLE_GUI;
        float max = canvasGui.bottom - PAN_KEEP_VISIBLE_GUI;
        if (min > max) {
            return (canvasGui.top + canvasGui.bottom - hudHeight) / 2f;
        }
        return Math.clamp(value, min, max);
    }

    private void updateScaleLabel() {
        scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", appliedMultiplier));
    }

    private void release() {
        if (released) {
            return;
        }
        saveDraft();
        released = true;
        if (transition != null) {
            transition.cancel();
            transition = null;
        }
        scene.setPreviewScale(1f);
        scene.clearPreviewPlacement();
    }

    private void refreshSnapshot() {
        snapshot = scene.editorSnapshot();
        if (snapshot == null) {
            return;
        }
        if (draft == null) {
            draft = snapshot.document();
        }
        if (selectedId == null || findNode(draft.root(), selectedId) == null) {
            selectedId = draft.root().id();
        }
        canvas.setSnapshot(snapshot);
        canvas.setSelectedId(selectedId);
        buildTree();
        updateInspector();
        updateValidation();
        updateHistoryButtons();
        scheduleSnapshotRefresh();
        /*MusicHud.getLogger(HudLayoutEditorView.class).info(
                "HUD editor settled: hud={} nodes={}", snapshot.hudRect(), snapshot.nodes().size());*/
    }

    /** Keeps the canvas boxes in sync with the live layout (size changes, transitions). */
    private void scheduleSnapshotRefresh() {
        if (released || snapshotLooping) {
            return;
        }
        snapshotLooping = true;
        postOnAnimation(() -> {
            snapshotLooping = false;
            if (released) {
                return;
            }
            HudScene.EditorSnapshot current = scene.editorSnapshot();
            if (current != null) {
                snapshot = current;
                canvas.setSnapshot(current);
                updateCurrentState();
            }
            scheduleSnapshotRefresh();
        });
    }

    private void select(String id) {
        if (id == null || id.equals(selectedId)) {
            return;
        }
        commitInspectorEdits();
        selectedId = id;
        canvas.setSelectedId(id);
        updateTreeSelection();
        updateToolbarSelection();
        updateInspector();
    }

    /** Recovers the last remaining frame with a selection; colour-only, so no rows are rebuilt. */
    private void updateTreeSelection() {
        for (TreeRow row : treeRows) {
            if (row.label() == null) {
                continue;
            }
            row.label().setTextColor(row.id().equals(selectedId)
                    ? Theme.EMPHASIZE_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR);
        }
    }

    private void commitInspectorEdits() {
        if (inspectorContent == null) {
            return;
        }
        View focused = inspectorContent.findFocus();
        if (focused != null) {
            focused.clearFocus();
        }
    }

    private TreeRow findTreeRow(String id) {
        for (TreeRow row : treeRows) {
            if (row.id().equals(id)) {
                return row;
            }
        }
        return null;
    }

    private void buildTree() {
        if (draft == null && snapshot != null) {
            draft = snapshot.document();
        }
        updateToolbarSelection();
        buildUnusedBar();
        if (snapshot == null) {
            treeContent.removeAllViews();
            treeRows.clear();
            rowViews.clear();
            return;
        }
        List<RowSpec> specs = buildRowSpecs(snapshot.nodes());
        Set<String> live = new HashSet<>();
        for (RowSpec spec : specs) {
            live.add(rowKey(spec));
        }
        var stale = rowViews.entrySet().iterator();
        while (stale.hasNext()) {
            var entry = stale.next();
            if (!live.contains(entry.getKey())) {
                treeContent.removeView(entry.getValue());
                stale.remove();
            }
        }
        treeRows.clear();
        for (RowSpec spec : specs) {
            treeRows.add(configureTreeRow(spec));
        }
        // Keep existing row views (so LayoutTransition can animate bounds) and only move/insert
        // the ones whose position changed.
        for (int i = 0; i < treeRows.size(); i++) {
            LinearLayout row = treeRows.get(i).row();
            if (row.getParent() == treeContent && treeContent.indexOfChild(row) == i) {
                continue;
            }
            if (row.getParent() == treeContent) {
                treeContent.removeView(row);
            }
            treeContent.addView(row, Math.min(i, treeContent.getChildCount()));
        }
        while (treeContent.getChildCount() > treeRows.size()) {
            treeContent.removeViewAt(treeContent.getChildCount() - 1);
        }
        Map<String, RowGeometry> settle = pendingSettle;
        if (settle != null) {
            pendingSettle = null;
            settleRows(settle);
        }
        host.invalidateRails();
    }

    /**
     * Document rows plus one margin strip per non-root box after its whole subtree. Strips at a
     * shared end are ordered innermost first, so each one is one outdent level.
     */
    private List<RowSpec> buildRowSpecs(List<HudScene.EditorNode> nodes) {
        int size = nodes.size();
        List<List<HudScene.EditorNode>> marginsByEnd = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            marginsByEnd.add(null);
        }
        for (int i = 0; i < size; i++) {
            HudScene.EditorNode node = nodes.get(i);
            if (node.depth() == 0) {
                continue;
            }
            NodeDoc doc = draft == null ? null : findNode(draft.root(), node.id());
            if (!(doc instanceof NodeDoc.BoxDoc)) {
                continue;
            }
            int end = i;
            while (end + 1 < size && nodes.get(end + 1).depth() > node.depth()) {
                end++;
            }
            List<HudScene.EditorNode> list = marginsByEnd.get(end);
            if (list == null) {
                list = new ArrayList<>();
                marginsByEnd.set(end, list);
            }
            list.add(node);
        }
        List<RowSpec> specs = new ArrayList<>(size * 2);
        for (int i = 0; i < size; i++) {
            HudScene.EditorNode node = nodes.get(i);
            NodeDoc doc = draft == null ? null : findNode(draft.root(), node.id());
            String parentId = doc == null ? null : HudLayoutEdits.parentOf(draft, node.id());
            int indexInParent = doc == null ? -1 : HudLayoutEdits.indexOf(draft, node.id());
            boolean box = doc instanceof NodeDoc.BoxDoc;
            int childCount = box ? ((NodeDoc.BoxDoc) doc).children().size() : 0;
            float baseAlpha = node.visible() ? 1f : 0.45f;
            specs.add(new RowSpec(node.id(), node.depth(), parentId, indexInParent, box,
                    childCount, baseAlpha, null));
            List<HudScene.EditorNode> endings = marginsByEnd.get(i);
            if (endings == null) {
                continue;
            }
            endings.sort((a, b) -> Integer.compare(b.depth(), a.depth()));
            for (HudScene.EditorNode owner : endings) {
                String ownerParent = draft == null ? null
                        : HudLayoutEdits.parentOf(draft, owner.id());
                int ownerIndex = draft == null ? -1 : HudLayoutEdits.indexOf(draft, owner.id());
                specs.add(new RowSpec("::margin::" + owner.id(), owner.depth(), ownerParent,
                        ownerIndex + 1, false, 0, 1f, owner.id()));
            }
        }
        return specs;
    }

    private static String rowKey(RowSpec spec) {
        return (spec.marginOwnerId() == null ? "n:" : "m:") + spec.id();
    }

    private TreeRow configureTreeRow(RowSpec spec) {
        String key = rowKey(spec);
        LinearLayout row = rowViews.get(key);
        if (row == null) {
            row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            rowViews.put(key, row);
        }
        row.setOnClickListener(null);
        row.setOnTouchListener(null);
        row.removeAllViews();
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) row.getLayoutParams();
        if (spec.marginOwnerId() != null) {
            row.setMinimumHeight(0);
            row.setPadding(0, 0, 0, 0);
            row.setAlpha(1f);
            params.height = dp(TREE_MARGIN_DP);
            row.setLayoutParams(params);
            return new TreeRow(spec.id(), spec.depth(), spec.parentId(), spec.indexInParent(),
                    false, 0, 1f, row, null, spec.marginOwnerId());
        }
        row.setMinimumHeight(dp(20));
        row.setPadding(dp(4 + spec.depth() * TREE_INDENT_DP), dp(2), dp(4), dp(2));
        row.setAlpha(spec.baseAlpha());
        params.height = WRAP_CONTENT;
        row.setLayoutParams(params);

        String iconPath = iconFor(spec.id());
        Image icon = iconPath == null ? null : ImageUtils.getImageFromResource(iconPath);
        if (icon != null) {
            ImageView iconView = new ImageView(getContext());
            iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iconView.setImageDrawable(new ScaledImageDrawable(getContext().getResources(),
                    icon, dp(14), dp(14)));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(14), dp(14));
            iconParams.setMargins(0, 0, dp(6), 0);
            row.addView(iconView, iconParams);
        }
        TextView label = new TextView(getContext());
        label.setText(spec.id());
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        label.setTextColor(spec.id().equals(selectedId)
                ? Theme.EMPHASIZE_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR);
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        if (spec.depth() == 0) {
            // Root cannot be reordered, so it only supports selection.
            row.setOnClickListener(v -> select(spec.id()));
        } else {
            row.setOnTouchListener(new TreeDragTouchListener(spec.id()));
        }
        return new TreeRow(spec.id(), spec.depth(), spec.parentId(), spec.indexInParent(),
                spec.box(), spec.childCount(), spec.baseAlpha(), row, label, null);
    }

    /** Tree icon of one node; {@code null} when the node is not in the draft (should not happen). */
    private String iconFor(String id) {
        NodeDoc node = draft == null ? null : findNode(draft.root(), id);
        if (node instanceof NodeDoc.BoxDoc box) {
            if (box.children().size() <= 1) {
                return ICON_DIR + "square.png";
            }
            return ICON_DIR + (box.direction() == FlexDirection.ROW
                    ? "layout_arrow_right.png" : "layout_arrow_down.png");
        }
        if (node instanceof NodeDoc.LeafDoc leaf) {
            return ICON_DIR + switch (leaf.kind()) {
                case COVER -> "images.png";
                case HEAD -> "square_user_round.png";
                case STATUS -> "badge.png";
                case LYRICS -> "captions.png";
                case PROGRESS -> "line_dot_left_horizontal.png";
                case TEXT -> "type.png";
            };
        }
        return null;
    }

    private LinearLayout toolbarRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(5));
        structureContent.addView(row, params);
        return row;
    }

    private void addZoomButton(LinearLayout header, String symbol, float factor) {
        TextView button = textButton(getContext(), symbol, ghostBackground);
        button.setPadding(0, 0, 0, 0);
        button.setOnClickListener(view -> zoomByButton(factor));
        header.addView(button, new LinearLayout.LayoutParams(dp(28), dp(32)));
    }

    private View toolButton(String iconName, String key, Runnable action) {
        LinearLayout button = new LinearLayout(getContext());
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER);
        ghostBackground.applyBackgroundTo(button);
        button.setOnClickListener(view -> action.run());
        boolean insert = key.startsWith("add");
        if (insert) {
            TextView plus = new TextView(getContext());
            plus.setText("+");
            plus.setTextSize(Theme.TEXT_SIZE_NORMAL);
            plus.setTextColor(Theme.NORMAL_TEXT_COLOR);
            button.addView(plus, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }
        Tooltip.attach(button, I18n.get(LANG + key));
        Image icon = ImageUtils.getImageFromResource(ICON_DIR + iconName + ".png");
        if (icon != null) {
            int size = dp(insert ? 14 : 16);
            ImageView image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            image.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), icon, size, size));
            button.addView(image, new LinearLayout.LayoutParams(size, size));
        }
        return button;
    }

    private View addTool(String iconName, String key, Runnable action) {
        View button = toolButton(iconName, key, action);
        float weight = key.startsWith("add") ? 1.25f : 1f;
        treeToolbar.addView(button, new LinearLayout.LayoutParams(0, dp(32), weight));
        return button;
    }

    private void addToolDivider() {
        View divider = new View(getContext());
        divider.setBackground(new ColorDrawable(0x30FFFFFF));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(1), dp(16));
        params.setMargins(dp(2), 0, dp(2), 0);
        treeToolbar.addView(divider, params);
    }

    private void updateToolbarSelection() {
        boolean selected = draft != null && selectedId != null && findNode(draft.root(), selectedId) != null;
        treeToolbar.setVisibility(selected ? View.VISIBLE : View.GONE);
        boolean editable = selected && !selectedId.equals(draft.root().id());
        setToolEnabled(wrapRowChip, editable);
        setToolEnabled(wrapColChip, editable);
        setToolEnabled(deleteChip, editable);
    }

    private static void setToolEnabled(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.32f);
    }

    private void buildUnusedBar() {
        unusedBar.removeAllViews();
        List<NodeDoc.LeafDoc> unused = draft == null ? List.of() : draft.unused();
        unusedSection.setVisibility(unused.isEmpty() ? View.GONE : View.VISIBLE);
        for (NodeDoc.LeafDoc leaf : unused) {
            unusedBar.addView(chip(leaf.id(), () -> restoreUnused(leaf)));
        }
    }

    private static String geometryKey(TreeRow row) {
        return (row.marginOwnerId() == null ? "n:" : "m:") + row.id();
    }

    private Map<String, RowGeometry> snapshotTreeRows() {
        Map<String, RowGeometry> result = new HashMap<>();
        for (TreeRow row : treeRows) {
            result.put(geometryKey(row), new RowGeometry(
                    row.row().getTop() + row.row().getTranslationY() * 2f,
                    row.row().getPaddingLeft() + row.row().getTranslationX() * 2f,
                    Math.max(1f, row.row().getHeight())));
        }
        return result;
    }

    /**
     * Springs every row from its pre-drop visual position (and indent) to the rebuilt slot. New
     * tops are accumulated from the captured heights: a rebuilt tree has no layout positions yet.
     */
    private void settleRows(Map<String, RowGeometry> previous) {
        if (previous == null || previous.isEmpty()) {
            return;
        }
        cancelTreeAnimations();
        List<Animator> animators = new ArrayList<>();
        float top = 0f;
        float fallbackHeight = 1f;
        for (TreeRow row : treeRows) {
            RowGeometry old = previous.get(geometryKey(row));
            if (old == null) {
                top += fallbackHeight;
                continue;
            }
            fallbackHeight = old.height();
            float dy = old.top() - top;
            float dx = old.left() - row.row().getPaddingLeft();
            if (Math.abs(dy) < 0.5f && Math.abs(dx) < 0.5f) {
                top += old.height();
                continue;
            }
            row.row().setTranslationY(dy * 0.5f);
            row.row().setTranslationX(dx * 0.5f);
            ObjectAnimator ty = ObjectAnimator.ofFloat(row.row(), View.TRANSLATION_Y,
                    dy * 0.5f, 0f);
            ty.setDuration(TREE_SETTLE_MS);
            ty.setInterpolator(TREE_SETTLE_SPRING);
            ObjectAnimator tx = ObjectAnimator.ofFloat(row.row(), View.TRANSLATION_X,
                    dx * 0.5f, 0f);
            tx.setDuration(TREE_SETTLE_MS);
            tx.setInterpolator(TREE_SETTLE_SPRING);
            animators.add(ty);
            animators.add(tx);
            top += old.height();
        }
        if (!animators.isEmpty()) {
            AnimatorSet set = new AnimatorSet();
            set.playTogether(animators);
            treeSettleAnimator = set;
            set.start();
        }
    }

    private void resetRowTransforms() {
        for (TreeRow row : treeRows) {
            row.row().setTranslationY(0f);
            row.row().setTranslationX(0f);
            row.row().setAlpha(row.baseAlpha());
            row.row().setTranslationZ(0f);
        }
    }

    private void cancelTreeAnimations() {
        cancelShiftAnimations();
        if (treeSettleAnimator != null) {
            treeSettleAnimator.cancel();
            treeSettleAnimator = null;
        }
    }

    private void cancelShiftAnimations() {
        for (ObjectAnimator animator : treeShiftAnimators) {
            animator.cancel();
        }
        treeShiftAnimators.clear();
    }

    private void updateDropTarget(TreeDrag drag, float contentY) {
        if (draft == null) {
            return;
        }
        float holeTop = drag.dragged.row().getTop();
        float probeY;
        if (drag.endFlat > drag.startFlat) {
            // A subtree leads with its near edge, so the feedback does not depend on its height.
            float dy = contentY - drag.startContentY;
            if (dy > 0f) {
                probeY = holeTop + drag.blockHeight + dy;
            } else if (dy < 0f) {
                probeY = holeTop + dy;
            } else {
                clearDropTarget(drag);
                return;
            }
        } else {
            if (contentY >= holeTop && contentY < holeTop + drag.blockHeight) {
                // The pointer is still inside the block's own slot: no drop, so a jitter release is a no-op.
                clearDropTarget(drag);
                return;
            }
            probeY = contentY;
        }
        List<TreeRow> visible = new ArrayList<>();
        TreeRow target = null;
        int targetIndex = -1;
        float fraction = 0f;
        for (int i = 0; i < treeRows.size(); i++) {
            if (inDraggedBlock(drag, i)) {
                continue;
            }
            TreeRow row = treeRows.get(i);
            int top = row.row().getTop();
            int height = Math.max(1, row.row().getHeight());
            if (target == null && probeY >= top && probeY < top + height) {
                target = row;
                targetIndex = visible.size();
                fraction = (probeY - top) / height;
            }
            visible.add(row);
        }
        if (visible.isEmpty()) {
            clearDropTarget(drag);
            return;
        }
        if (target == null) {
            TreeRow first = visible.getFirst();
            TreeRow last = visible.getLast();
            if (probeY < first.row().getTop()) {
                target = first;
                targetIndex = 0;
                fraction = 0f;
            } else if (probeY >= last.row().getTop() + Math.max(1, last.row().getHeight())) {
                if (drag.endFlat >= treeRows.size() - 1) {
                    // The block is the tail of the tree: dragging further down means staying put.
                    clearDropTarget(drag);
                    return;
                }
                target = last;
                targetIndex = visible.size() - 1;
                fraction = 1f;
            } else {
                // Between the remaining rows: the hole left by the dragged block.
                clearDropTarget(drag);
                return;
            }
        }
        int top = target.row().getTop();
        int height = Math.max(1, target.row().getHeight());
        float edge = dp(TREE_EDGE_DP);
        boolean topBand = probeY < top + edge;
        float bottomBandSize = Math.max(edge, target.row().getPaddingBottom());
        boolean bottomBand = probeY >= top + height - bottomBandSize;
        // Outdenting is keyed to the end of the whole (leaf) subtree; a box row's own bottom edge
        // stays inside the box, since its margin row right below is the outdent target.
        TreeRow owner = bottomBand && !target.box()
                ? subtreeEndOwner(visible, targetIndex) : null;
        boolean margin = target.marginOwnerId() != null;
        // The root has no siblings, so both halves of its row insert into it; its lower half must
        // never fall back to "after root", which has no parent and would cancel the drop.
        boolean rootTarget = !margin && target.box() && target.depth() == 0;
        DropZone zone;
        if (margin) {
            zone = DropZone.AFTER;
        } else if (rootTarget) {
            zone = DropZone.INTO;
        } else if (target.box()) {
            if (topBand) {
                zone = DropZone.BEFORE;
            } else if (canMoveInto(drag.dragged.id(), target.id())) {
                zone = DropZone.INTO;
            } else {
                zone = fraction < 0.5f ? DropZone.BEFORE : DropZone.AFTER;
            }
        } else if (owner != null) {
            zone = DropZone.AFTER;
        } else {
            zone = fraction < 0.5f ? DropZone.BEFORE : DropZone.AFTER;
        }
        TreeRow anchor = zone == DropZone.AFTER && owner != null ? owner : target;
        String parentId;
        int index;
        if (margin) {
            parentId = target.parentId();
            index = target.indexInParent();
        } else {
            switch (zone) {
                case INTO -> {
                    parentId = target.id();
                    index = 0;
                }
                case BEFORE -> {
                    parentId = target.parentId();
                    index = target.indexInParent();
                }
                default -> {
                    parentId = anchor.parentId();
                    index = anchor.indexInParent() + 1;
                }
            }
        }
        // The root is already an ancestor of every node, so dropping into it cannot add a new
        // background nesting level; bypassing the check keeps root drops from silently snapping back.
        if (parentId == null || (!rootTarget && !canMoveInto(drag.dragged.id(), parentId))) {
            clearDropTarget(drag);
            return;
        }
        // Preview the indent of the resolved parent slot, not the hovered row: hovering a margin
        // row that already sits right after the dragged node is a no-op and must not outdent.
        TreeRow parentRow = findTreeRow(parentId);
        int targetDepth = parentRow == null ? drag.dragged.depth() : parentRow.depth() + 1;
        if (target == drag.hover && zone == drag.zone && index == drag.index
                && targetDepth == drag.targetDepth && parentId.equals(drag.parentId)) {
            return;
        }
        drag.hover = target;
        drag.zone = zone;
        drag.parentId = parentId;
        drag.index = index;
        drag.targetDepth = targetDepth;
        updateTreeShifts(drag);
    }

    /**
     * The box subtree that ends at this row, moving one level out: a box row ends itself, a leaf
     * ends its parent. Returns {@code null} when the next visible row still belongs to that subtree.
     */
    private static TreeRow subtreeEndOwner(List<TreeRow> rows, int index) {
        TreeRow row = rows.get(index);
        int nextDepth = index + 1 < rows.size() ? rows.get(index + 1).depth() : 0;
        if (row.box()) {
            return nextDepth <= row.depth() ? row : null;
        }
        int parentDepth = row.depth() - 1;
        if (parentDepth < 1 || nextDepth > parentDepth) {
            return null;
        }
        for (int i = index - 1; i >= 0; i--) {
            TreeRow candidate = rows.get(i);
            if (candidate.marginOwnerId() != null) {
                continue;
            }
            if (candidate.depth() == parentDepth) {
                return candidate;
            }
            if (candidate.depth() < parentDepth) {
                break;
            }
        }
        return null;
    }

    private static boolean inDraggedBlock(TreeDrag drag, int flatIndex) {
        return flatIndex >= drag.startFlat && flatIndex <= drag.endFlat;
    }

    private void clearDropTarget(TreeDrag drag) {
        if (drag.hover == null && drag.parentId == null && drag.index < 0) {
            return;
        }
        drag.hover = null;
        drag.parentId = null;
        drag.index = -1;
        drag.targetDepth = drag.dragged.depth();
        cancelShiftAnimations();
        for (TreeRow row : treeRows) {
            shiftY(row, 0f);
            shiftX(row, 0f);
        }
    }

    /** Opens a gap the size of the dragged subtree under the pointer and previews its depth. */
    private void updateTreeShifts(TreeDrag drag) {
        cancelShiftAnimations();
        List<TreeRow> without = new ArrayList<>();
        for (int i = 0; i < treeRows.size(); i++) {
            if (!inDraggedBlock(drag, i)) {
                without.add(treeRows.get(i));
            }
        }
        int slot = insertionSlot(drag, without);
        int start = Math.min(drag.startFlat, without.size());
        float shift = drag.blockHeight * 0.5f;
        for (int i = 0; i < without.size(); i++) {
            TreeRow row = without.get(i);
            float target = 0f;
            if (i >= start && i < slot) {
                target = -shift;
            } else if (i >= slot && i < start) {
                target = shift;
            }
            shiftY(row, target);
        }
        float indent = (drag.targetDepth - drag.dragged.depth()) * dp(TREE_INDENT_DP) * 0.5f;
        for (int i = drag.startFlat; i <= drag.endFlat; i++) {
            shiftX(treeRows.get(i), indent);
        }
    }

    private void shiftY(TreeRow row, float target) {
        View view = row.row();
        if (Math.abs(view.getTranslationY() - target) < 0.1f) {
            view.setTranslationY(target);
            return;
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y,
                view.getTranslationY(), target);
        animator.setDuration(TREE_SHIFT_MS);
        animator.setInterpolator(TREE_SHIFT_SPRING);
        treeShiftAnimators.add(animator);
        animator.start();
    }

    private void shiftX(TreeRow row, float target) {
        View view = row.row();
        if (Math.abs(view.getTranslationX() - target) < 0.1f) {
            view.setTranslationX(target);
            return;
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_X,
                view.getTranslationX(), target);
        animator.setDuration(TREE_SHIFT_MS);
        animator.setInterpolator(TREE_SHIFT_SPRING);
        treeShiftAnimators.add(animator);
        animator.start();
    }

    private int insertionSlot(TreeDrag drag, List<TreeRow> without) {
        TreeRow target = drag.hover;
        if (target == null) {
            return Math.min(drag.startFlat, without.size());
        }
        int position = without.indexOf(target);
        if (position < 0) {
            return without.size();
        }
        if (drag.zone == DropZone.BEFORE) {
            return position;
        }
        if (drag.zone == DropZone.INTO) {
            // Into-zone drops become the first child, right below the box row.
            return position + 1;
        }
        if (target.marginOwnerId() != null) {
            // The margin row already ends the owner's whole subtree, so nothing below it belongs to
            // that owner; a depth walk would wrongly skip the owner's deeper siblings.
            return position + 1;
        }
        int depth = target.depth();
        int last = position;
        for (int i = position + 1; i < without.size(); i++) {
            if (without.get(i).depth() <= depth) {
                break;
            }
            last = i;
        }
        return last + 1;
    }

    private void applyTreeDrop(TreeDrag drag) {
        Map<String, RowGeometry> geometry = snapshotTreeRows();
        resetRowTransforms();
        if (draft == null || drag.parentId == null) {
            // No valid slot: spring the block back into place instead of teleporting it.
            pendingSettle = null;
            settleRows(geometry);
            return;
        }
        pendingSettle = geometry;
        HudLayoutEdits.EditResult result =
                HudLayoutEdits.moveTo(draft, drag.dragged.id(), drag.parentId, drag.index);
        if (result.document().equals(draft)) {
            pendingSettle = null;
            settleRows(geometry);
            return;
        }
        // The settle spring owns the drop animation; a layout transition on top would double it.
        int generation = ++treeTransitionGeneration;
        treeContent.setLayoutTransition(null);
        applyEdit(result);
        treeContent.postDelayed(() -> {
            if (generation == treeTransitionGeneration) {
                treeContent.setLayoutTransition(treeTransition);
            }
        }, 100);
    }

    private final class TreeDragTouchListener implements View.OnTouchListener {
        private final String rowId;
        private TreeRow entry;
        private float downRawX;
        private float downRawY;
        private float contentTopRaw;
        private boolean pressed;

        private TreeDragTouchListener(String rowId) {
            this.rowId = rowId;
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    entry = findTreeRow(rowId);
                    if (draft == null || entry == null || entry.depth() == 0
                            || entry.marginOwnerId() != null) {
                        return false;
                    }
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    contentTopRaw = downRawY - entry.row().getTop();
                    pressed = true;
                    view.setPressed(true);
                    host.setPanelDragLocked(true);
                    ViewParent parent = treeContent.getParent();
                    if (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!pressed) {
                        return false;
                    }
                    if (activeDrag == null) {
                        if (Math.abs(event.getRawX() - downRawX) < dp(TREE_DRAG_SLOP_DP)
                                && Math.abs(event.getRawY() - downRawY) < dp(TREE_DRAG_SLOP_DP)) {
                            return true;
                        }
                        beginDrag(entry, contentTopRaw, downRawY, event.getRawY());
                        if (activeDrag == null) {
                            return true;
                        }
                    }
                    dragRawY = event.getRawY();
                    float dy = dragRawY - downRawY;
                    for (int i = activeDrag.startFlat; i <= activeDrag.endFlat; i++) {
                        treeRows.get(i).row().setTranslationY(dy * 0.5f);
                    }
                    updateDropTarget(activeDrag, dragRawY - activeDrag.contentTopRaw);
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!pressed) {
                        return false;
                    }
                    pressed = false;
                    view.setPressed(false);
                    host.setPanelDragLocked(false);
                    ViewParent parent = treeContent.getParent();
                    if (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(false);
                    }
                    TreeDrag drag = activeDrag;
                    activeDrag = null;
                    dragScrollLooping = false;
                    if (drag == null) {
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            select(rowId);
                        }
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        applyTreeDrop(drag);
                    } else {
                        cancelTreeAnimations();
                        resetRowTransforms();
                    }
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
    }

    private void beginDrag(TreeRow entry, float contentTopRaw, float downRawY, float rawY) {
        int startFlat = treeRows.indexOf(entry);
        if (startFlat < 0) {
            return;
        }
        int endFlat = startFlat;
        while (endFlat + 1 < treeRows.size()) {
            TreeRow next = treeRows.get(endFlat + 1);
            boolean nested = next.depth() > entry.depth();
            boolean ownMargin = next.marginOwnerId() != null
                    && next.marginOwnerId().equals(entry.id());
            if (!nested && !ownMargin) {
                break;
            }
            endFlat++;
        }
        cancelTreeAnimations();
        resetRowTransforms();
        float blockHeight = Math.max(1f, treeRows.get(endFlat).row().getBottom()
                - entry.row().getTop());
        float startContentY = downRawY - contentTopRaw;
        activeDrag = new TreeDrag(entry, startFlat, endFlat, contentTopRaw, blockHeight,
                startContentY);
        dragRawY = rawY;
        for (int i = startFlat; i <= endFlat; i++) {
            treeRows.get(i).row().setTranslationZ(dp(4));
        }
        entry.row().setAlpha(0.9f);
        startDragScrollLoop();
    }

    private void startDragScrollLoop() {
        if (dragScrollLooping || released) {
            return;
        }
        dragScrollLooping = true;
        postOnAnimation(this::dragScrollTick);
    }

    /** Keeps extending the dragged gap while the pointer rests near a rail edge. */
    private void dragScrollTick() {
        if (!dragScrollLooping) {
            return;
        }
        TreeDrag drag = activeDrag;
        if (drag == null || released) {
            dragScrollLooping = false;
            return;
        }
        int delta = host.autoScrollStructure(dragRawY);
        if (delta != 0) {
            drag.contentTopRaw -= delta;
            updateDropTarget(drag, dragRawY - drag.contentTopRaw);
        }
        postOnAnimation(this::dragScrollTick);
    }

    /** Builds the full inspector once; per-selection updates only toggle visibility and values. */
    private void ensureInspectorForm() {
        if (inspectorBuilt) {
            return;
        }
        inspectorBuilt = true;
        LayoutTransition transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        transition.disableTransitionType(LayoutTransition.APPEARING);
        transition.disableTransitionType(LayoutTransition.DISAPPEARING);
        transition.disableTransitionType(LayoutTransition.CHANGE_APPEARING);
        transition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
        inspectorContent.setLayoutTransition(transition);

        addIdField();
        addReadOnlyRow("id", () -> selectedId == null ? "" : selectedId,
                target -> !target.box() && !target.text());
        addReadOnlyRow("kind", () -> {
            HudElementKind kind = currentKind();
            return kind == null ? "" : kind.id();
        }, target -> !target.box());
        addChoices("direction", new String[]{"row", "column"},
                () -> currentDirection(selectedId),
                raw -> {
                    if (selectedId != null) {
                        applyEdit(HudLayoutEdits.setDirection(draft, selectedId,
                                "row".equals(raw) ? FlexDirection.ROW : FlexDirection.COLUMN));
                    }
                },
                SHOW_BOX);
        addToggle("visible", "eye", "eye_off", () -> currentStyle().bool("visible", true),
                enabled -> editStyle(style -> enabled ? style.without("visible") : style.with("visible", false)),
                SHOW_ALWAYS);
        addCurrentStateRow();

        addSection("size", SHOW_ALWAYS);
        addSizeField("width");
        addSizeField("height");

        addSection("spacing", SHOW_ALWAYS);
        SegmentedBar spacing = new SegmentedBar(getContext(), true);
        spacing.addItem(new SegmentedBar.Item("padding", title("padding"), null, "padding"));
        spacing.addItem(new SegmentedBar.Item("margin", title("margin"), null, "margin"));
        spacing.setOnItemSelectedListener((key, index) -> updateInspector());
        registerInspectorRow(spacing, new LinearLayout.LayoutParams(MATCH_PARENT, dp(SegmentedBar.COMPACT_HEIGHT_DP)), SHOW_BOX, () -> {});
        registerInspectorRow(propertyLabel("margin"), rowParams(), target -> !target.box(), () -> {});
        addFourInputs("padding", target -> target.box() && spacing.getSelectedIndex() == 0);
        addFourInputs("margin", target -> !target.box() || spacing.getSelectedIndex() == 1);
        addLengthField("gap", "gap", "0", SHOW_BOX);

        addSection("flex", SHOW_ALWAYS);
        addNumberField("grow", "grow", "0", SHOW_ALWAYS);
        addNumberField("shrink", "shrink", "0", SHOW_ALWAYS);
        addNumberField("aspectRatio", "aspectRatio", "0", SHOW_ALWAYS);
        addEnumField("alignItems", "alignItems", AlignItems.class, AlignItems.START, SHOW_BOX);
        addEnumField("justifyContent", "justifyContent", JustifyContent.class,
                JustifyContent.START, SHOW_BOX);
        addEnumField("alignSelf", "alignSelf", AlignSelf.class, AlignSelf.AUTO, SHOW_ALWAYS);

        addSection("appearance", SHOW_ALWAYS);
        addRadiusField(SHOW_ALWAYS);
        addTemplateField(SHOW_TEXT);
        addEnumField("textAlign", "textAlign", TextAlign.class, TextAlign.LEFT, SHOW_TEXT);
        addColorField("textColor", "textColor", Theme.NORMAL_TEXT_COLOR, SHOW_TEXT);
        inspectorFontSizeField = addLengthField("fontSize", "fontSize", "", SHOW_FONT);
        addLengthField("subFontSize", "subFontSize", "5", SHOW_LYRICS);
        addLengthField("lineSpacing", "lineSpacing", "2", SHOW_LYRICS);
        addColorField("lyricsColor", "lyricsColor", Theme.HUD_FADE_COLOR, SHOW_LYRICS);
        addColorField("lyricsHighlightColor", "lyricsHighlightColor",
                Theme.HUD_EMPHASIZE_COLOR, SHOW_LYRICS);
        addColorField("lyricsTranslationColor", "lyricsTranslationColor",
                Theme.HUD_FADE_COLOR, SHOW_LYRICS);

        addSection("background", SHOW_BACKGROUND);
        addToggle("fluid", "layers", "square", () -> currentStyle().background() != null,
                enabled -> editStyle(style -> enabled ? style.with("background", BackgroundDoc.DEFAULT)
                        : style.without("background")), SHOW_ALWAYS);
        addBackgroundNumber("mix", SHOW_BACKGROUND_PARAMS);
        addBackgroundNumber("vividnessMix", SHOW_BACKGROUND_PARAMS);
        addBackgroundNumber("blackOverlay", SHOW_BACKGROUND_PARAMS);
        addBackgroundNumber("darken", SHOW_BACKGROUND_PARAMS);
        addBackgroundNumber("blur", SHOW_BACKGROUND_PARAMS);

        addSection("behavior", SHOW_ALWAYS);
        addToggle("marquee", "move_horizontal", "type", () -> currentStyle().bool("marquee", true),
                enabled -> editStyle(style -> enabled ? style.without("marquee") : style.with("marquee", false)),
                SHOW_TEXT);
        addVisibleWhenField(SHOW_ALWAYS);
        addConditionGuide();
    }

    private void updateInspector() {
        if (snapshot == null) {
            return;
        }
        if (draft == null) {
            draft = snapshot.document();
        }
        ensureInspectorForm();
        NodeDoc node = findNode(draft.root(), selectedId);
        if (node == null) {
            return;
        }
        InspectorTarget target = inspectorTarget(node);
        inspectorUpdating = true;
        try {
            applyInspectorRows(inspectorHeadRows, target, true);
            for (InspectorSection section : inspectorSections) {
                boolean allowed = section.visible.test(target);
                boolean any = applyInspectorRows(section.rows, target, allowed);
                section.header.setVisibility(any ? View.VISIBLE : View.GONE);
            }
        } finally {
            inspectorUpdating = false;
        }
        if (inspectorFontSizeField != null
                && inspectorFontSizeField.getVisibility() == View.VISIBLE) {
            HudElementKind kind = target.kind();
            inspectorFontSizeField.setHint(kind == null ? "" : trim(kind.defaultFontSize()));
        }
        updateCurrentState();
        host.invalidateRails();
    }

    /** Visibility-only pass used while a text field is being typed; values must not be rewritten. */
    private void updateInspectorVisibility() {
        if (!inspectorBuilt) {
            return;
        }
        NodeDoc node = draft == null ? null : findNode(draft.root(), selectedId);
        if (node == null) {
            return;
        }
        InspectorTarget target = inspectorTarget(node);
        for (InspectorRow row : inspectorHeadRows) {
            row.view().setVisibility(row.visible().test(target) ? View.VISIBLE : View.GONE);
        }
        for (InspectorSection section : inspectorSections) {
            boolean allowed = section.visible.test(target);
            boolean any = false;
            for (InspectorRow row : section.rows) {
                boolean visible = allowed && row.visible().test(target);
                row.view().setVisibility(visible ? View.VISIBLE : View.GONE);
                any |= visible;
            }
            section.header.setVisibility(any ? View.VISIBLE : View.GONE);
        }
        host.invalidateRails();
    }

    private boolean applyInspectorRows(List<InspectorRow> rows, InspectorTarget target,
                                       boolean allowed) {
        boolean any = false;
        for (InspectorRow row : rows) {
            boolean visible = allowed && row.visible().test(target);
            row.view().setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) {
                any = true;
                row.refresh().run();
            }
        }
        return any;
    }

    private InspectorTarget inspectorTarget(NodeDoc node) {
        boolean box = node instanceof NodeDoc.BoxDoc;
        HudElementKind kind = node instanceof NodeDoc.LeafDoc leaf ? leaf.kind() : null;
        return new InspectorTarget(box, kind,
                box && !hasBackgroundAncestor(node.id()),
                currentStyle().background() != null);
    }

    private HudElementKind currentKind() {
        NodeDoc node = draft == null ? null : findNode(draft.root(), selectedId);
        return node instanceof NodeDoc.LeafDoc leaf ? leaf.kind() : null;
    }

    private StyleDoc currentStyle() {
        NodeDoc node = draft == null ? null : findNode(draft.root(), selectedId);
        return node == null ? StyleDoc.EMPTY : node.style();
    }

    private String currentDirection(String id) {
        NodeDoc node = draft == null ? null : findNode(draft.root(), id);
        return node instanceof NodeDoc.BoxDoc box
                ? box.direction().name().toLowerCase(Locale.ROOT) : "row";
    }

    private void editStyle(java.util.function.UnaryOperator<StyleDoc> edit) {
        if (draft == null || selectedId == null) {
            return;
        }
        HudLayoutDocument updated = HudLayoutEdits.mapNode(draft, selectedId, edit);
        if (updated.equals(draft)) {
            return;
        }
        recordHistory("style:" + selectedId);
        draft = updated;
        scene.applyDocument(draft);
        snapshot = scene.editorSnapshot();
        if (snapshot != null) {
            canvas.setSnapshot(snapshot);
        }
        updateCurrentState();
        updateInspectorVisibility();
        updateValidation();
        updateHistoryButtons();
    }

    private void applyEdit(HudLayoutEdits.EditResult result) {
        if (draft == null || result == null || result.document() == null) {
            return;
        }
        HudLayoutDocument next = result.document();
        if (next.equals(draft)) {
            updateInspector();
            return;
        }
        recordHistory(null);
        draft = next;
        if (result.selectedId() != null) {
            selectedId = result.selectedId();
        }
        if (selectedId == null || findNode(draft.root(), selectedId) == null) {
            selectedId = draft.root().id();
        }
        scene.applyDocument(draft);
        snapshot = scene.editorSnapshot();
        if (snapshot != null) {
            canvas.setSnapshot(snapshot);
            canvas.setSelectedId(selectedId);
        }
        buildTree();
        updateInspector();
        updateValidation();
        updateHistoryButtons();
    }

    private void addBox(FlexDirection direction) {
        applyEdit(insertAtSelection(newBox(direction)));
    }

    private void wrapSelection(FlexDirection direction) {
        if (draft == null || selectedId == null) {
            return;
        }
        applyEdit(HudLayoutEdits.wrap(draft, selectedId, direction));
    }

    private void deleteSelection() {
        if (draft == null || selectedId == null || selectedId.equals(draft.root().id())) {
            return;
        }
        applyEdit(HudLayoutEdits.remove(draft, selectedId));
    }

    private void restoreUnused(NodeDoc.LeafDoc leaf) {
        if (draft == null) {
            return;
        }
        applyEdit(insertAtSelection(leaf));
    }

    private void commitRename(String oldId, String requested) {
        if (draft == null) {
            return;
        }
        NodeDoc node = findNode(draft.root(), oldId);
        if (!(node instanceof NodeDoc.BoxDoc)
                && !(node instanceof NodeDoc.LeafDoc leaf && leaf.kind().isText())) {
            return;
        }
        applyEdit(HudLayoutEdits.rename(draft, oldId, requested));
    }

    private HudLayoutEdits.EditResult insertAtSelection(NodeDoc node) {
        if (draft == null || node == null) {
            return null;
        }
        NodeDoc selected = selectedId == null ? null : findNode(draft.root(), selectedId);
        if (selected instanceof NodeDoc.BoxDoc box) {
            return HudLayoutEdits.insert(draft, box.id(), -1, node);
        }
        if (selected != null) {
            String parentId = HudLayoutEdits.parentOf(draft, selected.id());
            int index = HudLayoutEdits.indexOf(draft, selected.id()) + 1;
            return HudLayoutEdits.insert(draft, parentId, index, node);
        }
        return HudLayoutEdits.insert(draft, draft.root().id(), -1, node);
    }

    private NodeDoc.BoxDoc newBox(FlexDirection direction) {
        if (draft == null) {
            return null;
        }
        String id = HudLayoutEdits.uniqueId(draft,
                direction == FlexDirection.ROW ? "row" : "col", null);
        return new NodeDoc.BoxDoc(id, direction, StyleDoc.EMPTY, List.of());
    }

    private NodeDoc.LeafDoc newText() {
        if (draft == null) {
            return null;
        }
        String id = HudLayoutEdits.uniqueId(draft, "text", null);
        StyleDoc style = StyleDoc.EMPTY
                .with("template", "{name}")
                .with("fontSize", Length.du(7));
        return new NodeDoc.LeafDoc(id, HudElementKind.TEXT, style);
    }

    private boolean canMoveInto(String sourceId, String targetId) {
        if (draft == null || sourceId == null) {
            return false;
        }
        NodeDoc source = findNode(draft.root(), sourceId);
        NodeDoc target = findNode(draft.root(), targetId);
        if (source == null || !(target instanceof NodeDoc.BoxDoc)) {
            return false;
        }
        if (targetId.equals(sourceId) || HudLayoutEdits.isDescendant(source, targetId)) {
            return false;
        }
        return !hasBackground(source)
                || (!hasBackground(target) && !hasBackgroundAncestor(targetId));
    }

    private static boolean hasBackground(NodeDoc node) {
        if (node.style().background() != null) {
            return true;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                if (hasBackground(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recordHistory(String mergeKey) {
        if (draft == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (mergeKey != null && mergeKey.equals(lastMergeKey)
                && now - lastMergeAt < HISTORY_MERGE_MS) {
            lastMergeAt = now;
            return;
        }
        lastMergeKey = mergeKey;
        lastMergeAt = now;
        undoStack.push(new HistoryEntry(draft, selectedId));
        if (undoStack.size() > HISTORY_LIMIT) {
            undoStack.removeLast();
        }
        redoStack.clear();
        updateHistoryButtons();
    }

    private void undo() {
        if (undoStack.isEmpty() || draft == null) {
            return;
        }
        redoStack.push(new HistoryEntry(draft, selectedId));
        restore(undoStack.pop());
    }

    private void redo() {
        if (redoStack.isEmpty() || draft == null) {
            return;
        }
        undoStack.push(new HistoryEntry(draft, selectedId));
        restore(redoStack.pop());
    }

    private void restore(HistoryEntry entry) {
        commitInspectorEdits();
        draft = entry.document();
        selectedId = findNode(draft.root(), entry.selectedId()) == null
                ? draft.root().id() : entry.selectedId();
        lastMergeKey = null;
        scene.applyDocument(draft);
        snapshot = scene.editorSnapshot();
        if (snapshot != null) {
            canvas.setSnapshot(snapshot);
            canvas.setSelectedId(selectedId);
        }
        buildTree();
        updateInspector();
        updateValidation();
        updateHistoryButtons();
    }

    private void updateHistoryButtons() {
        setToolEnabled(undoButton, !undoStack.isEmpty());
        setToolEnabled(redoButton, !redoStack.isEmpty());
    }

    private void updateValidation() {
        validationErrors = draft == null ? List.of()
                : new HudLayoutValidator().validate(draft).stream()
                        .filter(LayoutIssue::isError).toList();
        if (validationErrors.isEmpty()) {
            structureError.setVisibility(View.GONE);
            return;
        }
        LayoutIssue first = validationErrors.getFirst();
        structureError.setText(I18n.get(LANG + "invalid") + "\n" + first.path() + ": " + first.message());
        structureError.setVisibility(View.VISIBLE);
    }

    private void addSection(String label,
                            java.util.function.Predicate<InspectorTarget> visible) {
        TextView view = new TextView(getContext());
        view.setText(title(label));
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(10), 0, dp(2));
        inspectorContent.addView(view, params);
        currentSection = new InspectorSection(view, visible);
        inspectorSections.add(currentSection);
    }

    private void registerInspectorRow(View row, LinearLayout.LayoutParams params,
                                      java.util.function.Predicate<InspectorTarget> visible,
                                      Runnable refresh) {
        InspectorRow entry = new InspectorRow(row, visible, refresh);
        if (currentSection != null) {
            currentSection.rows.add(entry);
        } else {
            inspectorHeadRows.add(entry);
        }
        inspectorContent.addView(row, params);
    }

    private void setInspectorFieldText(EditText field, String text) {
        if (!text.contentEquals(field.getText())) {
            field.setText(text);
        }
    }

    private TextView labelView(String label) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        return view;
    }

    private TextView propertyLabel(String key) {
        TextView label = labelView(title(key));
        String hint = InspectorControls.propertyKey(key + ".hint");
        String field = "fluid".equals(key) ? "background" : key;
        if (I18n.exists(hint)) {
            Image icon = ImageUtils.getImageFromResource(ICON_DIR + "info.png");
            if (icon != null) {
                SpannableString caption = new SpannableString(label.getText() + "  \uFFFC");
                caption.setSpan(ImageUtils.getIconSpan(icon, 0.7f), caption.length() - 1, caption.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label.setText(caption);
            }
            Tooltip.attach(label, field + "\n" + I18n.get(hint));
        } else {
            Tooltip.attach(label, field);
        }
        return label;
    }

    private EditText addTextField(String label, String placeholder,
                                  java.util.function.Supplier<String> current,
                                  java.util.function.Consumer<String> commit,
                                  java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(propertyLabel(label), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.45f));
        EditText field = input(placeholder, commit);
        row.addView(field, new LinearLayout.LayoutParams(0, dp(26), 0.55f));
        registerInspectorRow(row, rowParams(), visible, () -> setInspectorFieldText(field, current.get()));
        return field;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(1), 0, dp(1));
        return params;
    }

    private EditText input(String placeholder, java.util.function.Consumer<String> commit) {
        EditText field = new EditText(getContext());
        field.setSingleLine(true);
        field.setTextSize(Theme.TEXT_SIZE_NORMAL);
        field.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        field.setPadding(dp(4), 0, dp(4), 0);
        field.setHint(placeholder);
        ShapeDrawable surface = new ShapeDrawable();
        surface.setColor(0x0FFFFFFF);
        surface.setCornerRadius(dp(6));
        field.setBackground(surface);
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!inspectorUpdating) {
                    commit.accept(s.toString());
                }
            }
        });
        return field;
    }

    /** Box / text id editor: renames the node it is bound to, de-duplicating through a {@code _1} suffix. */
    private void addIdField() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(propertyLabel("id"), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.4f));
        EditText field = new EditText(getContext());
        field.setSingleLine(true);
        field.setTextSize(Theme.TEXT_SIZE_NORMAL);
        field.setText(selectedId == null ? "" : selectedId);
        field.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEY_ENTER && event.getAction() == KeyEvent.ACTION_DOWN) {
                field.clearFocus();
                return true;
            }
            return false;
        });
        field.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus && !inspectorUpdating && inspectorIdBound != null) {
                String text = field.getText().toString();
                if (!text.equals(inspectorIdBound)) {
                    commitRename(inspectorIdBound, text);
                }
            }
        });
        row.addView(field, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.6f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(1), 0, dp(1));
        registerInspectorRow(row, params, target -> target.box() || target.text(), () -> {
            inspectorIdBound = selectedId;
            setInspectorFieldText(field, selectedId == null ? "" : selectedId);
        });
    }

    private LinearLayout propertyRow(String key) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(propertyLabel(key), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        if (!key.equals("width") && !key.equals("height")) {
            row.addView(new View(getContext()), new LinearLayout.LayoutParams(0, 1, 1f));
            return row;
        }
        TextView detail = labelView("");
        detail.setTextColor(Theme.TERTIARY_TEXT_COLOR);
        if ("width".equals(key)) {
            measuredWidthLabel = detail;
        } else if ("height".equals(key)) {
            measuredHeightLabel = detail;
        }
        detail.setSingleLine(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
        params.setMargins(16, 0, 0, 0);
        row.addView(detail, params);
        return row;
    }

    private void addToggle(String key, String on, String off, java.util.function.BooleanSupplier current,
                           java.util.function.Consumer<Boolean> commit,
                           java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(key);
        ToggleIconButton button = InspectorControls.toggle(getContext(), on, off, "disable", "enable");
        ghostBackground.applyBackgroundTo(button).setCornerRadius(dp(SegmentedBar.COMPACT_CORNER_RADIUS_DP));
        button.setOnClickListener(view -> {
            commit.accept(button.isChecked());
            updateInspector();
        });
        row.addView(button, new LinearLayout.LayoutParams(dp(SegmentedBar.COMPACT_WIDTH_DP),
                dp(SegmentedBar.COMPACT_HEIGHT_DP)));
        registerInspectorRow(row, rowParams(), visible, () -> {
            boolean enabled = current.getAsBoolean();
            button.setChecked(enabled);
            button.setAlpha(enabled ? 1f : 0.55f);
        });
    }

    private void addChoices(String key, String[] options, java.util.function.Supplier<String> current,
                            java.util.function.Consumer<String> pick,
                            java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(key);
        boolean directional = key.equals("alignItems") || key.equals("alignSelf") || key.equals("justifyContent");
        SegmentedBar[] bars = new SegmentedBar[directional ? 2 : 1];
        for (int index = 0; index < bars.length; index++) {
            SegmentedBar bar = InspectorControls.choices(getContext(), key, options,
                    index == 1 || key.equals("height"));
            bar.setOnItemSelectedListener((value, position) -> {
                if (!inspectorUpdating) {
                    pick.accept(value);
                    updateInspector();
                }
            });
            row.addView(bar, new LinearLayout.LayoutParams(dp(SegmentedBar.COMPACT_WIDTH_DP) * options.length,
                    dp(SegmentedBar.COMPACT_HEIGHT_DP)));
            bars[index] = bar;
        }
        registerInspectorRow(row, rowParams(), visible, () -> {
            boolean vertical = false;
            if (directional) {
                String owner = key.equals("alignSelf") ? HudLayoutEdits.parentOf(draft, selectedId) : selectedId;
                boolean column = owner != null && currentDirection(owner).equals("column");
                vertical = key.equals("justifyContent") ? column : !column;
            }
            int active = vertical ? 1 : 0;
            for (int index = 0; index < bars.length; index++) {
                bars[index].setVisibility(index == active ? View.VISIBLE : View.GONE);
            }
            bars[active].setSelectedIndex(Arrays.asList(options).indexOf(current.get()), false);
        });
    }

    private void addColorField(String key, String label, int fallback,
                               java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(label);
        ShapeDrawable swatch = new ShapeDrawable();
        swatch.setCornerRadius(dp(4));
        swatch.setStroke(dp(1), 0x60FFFFFF);
        View preview = new View(getContext());
        preview.setBackground(swatch);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(16), dp(16));
        params.setMargins(0, 0, dp(5), 0);
        row.addView(preview, params);
        EditText field = input("#AARRGGBB", raw -> editStyle(style -> {
            if (raw.isBlank()) {
                swatch.setColor(fallback);
                return style.without(key);
            }
            ColorDoc parsed = ColorDoc.parse(raw);
            if (parsed == null) {
                return style;
            }
            swatch.setColor(parsed.value());
            return style.with(key, parsed);
        }));
        row.addView(field, new LinearLayout.LayoutParams(dp(96), dp(26)));
        registerInspectorRow(row, rowParams(), visible, () -> {
            ColorDoc color = currentStyle().color(key);
            int value = color == null ? fallback : color.value();
            swatch.setColor(value);
            setInspectorFieldText(field, ColorDoc.format(value));
        });
    }

    private void addTemplateField(java.util.function.Predicate<InspectorTarget> visible) {
        addTextField("template", "", () -> {
            String template = currentStyle().template();
            return template == null ? "" : template;
        }, raw -> editStyle(style -> raw.isEmpty()
                ? style.without("template") : style.with("template", raw)), visible);
    }

    private EditText addLengthField(String key, String label, String placeholder,
                                    java.util.function.Predicate<InspectorTarget> visible) {
        return addTextField(label, placeholder, () -> {
            Length length = currentStyle().length(key);
            return length == null ? "" : formatLength(length);
        }, raw -> editStyle(style -> {
            if (raw.isBlank()) {
                return style.without(key);
            }
            Length parsed = Length.parse(raw);
            return parsed == null ? style : style.with(key, parsed);
        }), visible);
    }

    private void addNumberField(String key, String label, String placeholder,
                                java.util.function.Predicate<InspectorTarget> visible) {
        addTextField(label, placeholder, () -> {
            StyleDoc style = currentStyle();
            return style.has(key) ? trim(style.number(key, 0)) : "";
        }, raw -> editStyle(style -> {
            if (raw.isBlank()) {
                return style.without(key);
            }
            try {
                return style.with(key, Float.parseFloat(raw.trim()));
            } catch (NumberFormatException e) {
                return style;
            }
        }), visible);
    }

    private void addFourInputs(String key, java.util.function.Predicate<InspectorTarget> visible) {
        boolean radius = key.equals("radius");
        EditText[] fields = new EditText[4];
        class Binding {
            InspectorControls.FourInputs control;

            void refresh(int editing) {
                String[] values;
                if (radius) {
                    RadiusDoc.Value[] corners = currentStyle().radius().values();
                    values = Arrays.stream(corners).map(HudLayoutEditorView::formatCorner).toArray(String[]::new);
                    control.setCorners(corners);
                } else {
                    InsetsDoc insets = currentStyle().insets(key);
                    values = new String[]{formatLength(insets.left()), formatLength(insets.top()),
                            formatLength(insets.right()), formatLength(insets.bottom())};
                }
                control.refresh(selectedId, values, editing);
            }

            void commit(int index, String raw) {
                boolean linked = control.linked();
                if (radius) {
                    RadiusDoc.Value parsed = RadiusDoc.Value.parse(raw.isBlank() ? "0" : raw);
                    if (parsed == null) {
                        return;
                    }
                    editStyle(style -> {
                        RadiusDoc.Value[] corners = style.radius().values();
                        if (linked) {
                            Arrays.fill(corners, parsed);
                        } else {
                            corners[index] = parsed;
                        }
                        return style.with(key, RadiusDoc.of(corners[0], corners[1], corners[2], corners[3]));
                    });
                } else {
                    Length parsed = raw.isBlank() ? Length.ZERO : Length.parse(raw);
                    if (parsed == null || !Float.isFinite(parsed.value())) {
                        return;
                    }
                    editStyle(style -> {
                        InsetsDoc insets = style.insets(key);
                        Length[] values = {insets.left(), insets.top(), insets.right(), insets.bottom()};
                        if (linked) {
                            Arrays.fill(values, parsed);
                        } else {
                            values[index] = parsed;
                        }
                        return style.with(key, new InsetsDoc(values[0], values[1], values[2], values[3]));
                    });
                }
                inspectorUpdating = true;
                try {
                    refresh(index);
                } finally {
                    inspectorUpdating = false;
                }
            }
        }
        Binding binding = new Binding();
        for (int index = 0; index < fields.length; index++) {
            int side = index;
            fields[index] = input("0", raw -> binding.commit(side, raw));
        }
        binding.control = new InspectorControls.FourInputs(getContext(), fields, radius);
        registerInspectorRow(binding.control, rowParams(), visible, () -> binding.refresh(-1));
    }

    private void addSizeField(String key) {
        Map<String, SizeDoc> previous = new HashMap<>();
        addChoices(key, new String[]{"fixed", "wrap", "match"},
                () -> modeName(currentStyle().size(key, SizeDoc.WRAP).mode()),
                raw -> editStyle(style -> {
                    SizeDoc size = style.size(key, SizeDoc.WRAP);
                    SizeSpec.Mode mode = modeOf(raw);
                    if (!size.isFixed() && mode != SizeSpec.Mode.FIXED) {
                        return style.with(key, new SizeDoc(mode, null, size.min(), size.max()));
                    }
                    SizeDoc cached = previous.put(selectedId, size);
                    if (mode == SizeSpec.Mode.FIXED) {
                        Length value = cached != null && cached.isFixed() ? cached.value() : size.value();
                        return style.with(key, SizeDoc.fixed(value == null ? Length.du(10) : value));
                    }
                    SizeDoc bounds = size.isFixed() && cached != null ? cached : size;
                    return style.with(key, new SizeDoc(mode, null, bounds.min(), bounds.max()));
                }), SHOW_ALWAYS);
        addTextField("value", "0", () -> {
            Length value = currentStyle().size(key, SizeDoc.WRAP).value();
            return value == null ? "" : formatLength(value);
        }, raw -> editStyle(style -> {
            Length parsed = Length.parse(raw);
            return parsed == null || !Float.isFinite(parsed.value()) ? style : style.with(key, SizeDoc.fixed(parsed));
        }), target -> currentStyle().size(key, SizeDoc.WRAP).isFixed());
        LinearLayout bounds = new LinearLayout(getContext());
        bounds.setOrientation(LinearLayout.HORIZONTAL);
        bounds.setGravity(Gravity.CENTER_VERTICAL);
        EditText min = addSizeBound(bounds, key, true);
        EditText max = addSizeBound(bounds, key, false);
        registerInspectorRow(bounds, rowParams(), target -> !currentStyle().size(key, SizeDoc.WRAP).isFixed(), () -> {
            SizeDoc size = currentStyle().size(key, SizeDoc.WRAP);
            setInspectorFieldText(min, size.min() == null ? "" : formatLength(size.min()));
            setInspectorFieldText(max, size.max() == null ? "" : formatLength(size.max()));
        });
    }

    private EditText addSizeBound(LinearLayout row, String key, boolean min) {
        TextView label = propertyLabel(min ? "min" : "max");
        label.setPadding(min ? 0 : dp(8), 0, dp(4), 0);
        row.addView(label, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        EditText field = input(min ? "0" : "auto", raw -> editStyle(style -> {
            SizeDoc size = style.size(key, SizeDoc.WRAP);
            Length parsed = raw.isBlank() ? null : Length.parse(raw);
            if ((!raw.isBlank() && parsed == null) || (parsed != null && !Float.isFinite(parsed.value()))) {
                return style;
            }
            return style.with(key, min
                    ? new SizeDoc(size.mode(), size.value(), parsed, size.max())
                    : new SizeDoc(size.mode(), size.value(), size.min(), parsed));
        }));
        row.addView(field, new LinearLayout.LayoutParams(0, dp(26), 1f));
        return field;
    }

    private <E extends Enum<E>> void addEnumField(String key, String label, Class<E> type, E fallback,
                                                  java.util.function.Predicate<InspectorTarget> visible) {
        String[] options = Arrays.stream(type.getEnumConstants())
                .map(constant -> constant.name().toLowerCase(Locale.ROOT))
                .toArray(String[]::new);
        addChoices(label, options,
                () -> currentStyle().choice(key, type, fallback).name().toLowerCase(Locale.ROOT),
                raw -> editStyle(style -> style.with(key, Enum.valueOf(type, raw.toUpperCase(Locale.ROOT)))),
                visible);
    }

    private void addRadiusField(java.util.function.Predicate<InspectorTarget> visible) {
        addChoices("radius", new String[]{"auto", "manual"},
                () -> currentStyle().radius() instanceof RadiusDoc.Auto ? "auto" : "manual",
                raw -> editStyle(style -> raw.equals("auto") ? style.without("radius")
                        : style.with("radius", new RadiusDoc.Fixed(Corners.all(5)))), visible);
        addFourInputs("radius", visible.and(target -> !(currentStyle().radius() instanceof RadiusDoc.Auto)));
    }

    private boolean hasBackgroundAncestor(String id) {
        return draft != null && hasBackgroundAncestor(draft.root(), id, false);
    }

    private static boolean hasBackgroundAncestor(NodeDoc node, String id, boolean ancestorHas) {
        if (node.id().equals(id)) {
            return ancestorHas;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            boolean childHas = ancestorHas || node.style().background() != null;
            for (NodeDoc child : box.children()) {
                if (hasBackgroundAncestor(child, id, childHas)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void addBackgroundNumber(String key,
                                     java.util.function.Predicate<InspectorTarget> visible) {
        addTextField(key, backgroundPlaceholder(key), () -> {
            BackgroundDoc background = currentStyle().background();
            if (background == null) {
                return "";
            }
            float value = switch (key) {
                case "mix" -> background.mix();
                case "vividnessMix" -> background.vividnessMix();
                case "blackOverlay" -> background.blackOverlay();
                case "darken" -> background.darken();
                case "blur" -> background.blur();
                default -> -1f;
            };
            return value < 0 ? "" : trim(value);
        }, raw -> editStyle(style -> {
            BackgroundDoc background = style.background();
            if (background == null) {
                return style;
            }
            float value;
            try {
                value = raw.isBlank() ? -1f : Float.parseFloat(raw.trim());
            } catch (NumberFormatException e) {
                return style;
            }
            BackgroundDoc updated = switch (key) {
                case "mix" -> background.withMix(value);
                case "vividnessMix" -> background.withVividnessMix(value);
                case "blackOverlay" -> background.withBlackOverlay(value);
                case "darken" -> background.withDarken(value);
                case "blur" -> background.withBlur(value);
                default -> background;
            };
            return style.with("background", updated);
        }), visible);
    }

    /** The value an empty background field falls back to; shown so the default is discoverable. */
    private static String backgroundPlaceholder(String key) {
        ClientConfig config = ClientConfig.getInstance();
        return switch (key) {
            case "mix" -> trim((float) config.getHudBackgroundFluidOpacity());
            case "vividnessMix" -> "0";
            case "blackOverlay" -> trim((float) config.getHudBackgroundSamplingBlackOverlay());
            case "darken" -> trim(1f - FluidBackgroundSettings.BACKGROUND_OVERALL_BRIGHTNESS);
            case "blur" -> trim((float) config.getHudBackgroundBlurRadius());
            default -> "";
        };
    }

    private void addVisibleWhenField(java.util.function.Predicate<InspectorTarget> visible) {
        addTextField("visibleWhen", "", () -> {
            String value = currentStyle().text("visibleWhen");
            return value == null ? "" : value;
        }, raw -> editStyle(style -> raw.isBlank()
                ? style.without("visibleWhen") : style.with("visibleWhen", raw.trim())), visible);
    }

    private void addConditionGuide() {
        LinearLayout guide = new LinearLayout(getContext());
        guide.setOrientation(LinearLayout.VERTICAL);
        guide.setPadding(0, dp(8), 0, 0);
        addGuideLine(guide, title("conditions.purpose"), title("conditions.operators"), 0);
        TextView heading = labelView(title("conditions.available"));
        heading.setPadding(0, dp(8), 0, dp(2));
        guide.addView(heading, rowParams());
        for (String signal : List.of("nowPlaying", "lyrics", "title", "artists", "album", "playerHead", "statusIcon")) {
            addGuideLine(guide, signal, title("conditions." + signal), dp(12));
        }
        inspectorContent.addView(guide, rowParams());
    }

    private void addGuideLine(LinearLayout guide, String name, String description, int indent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(indent, dp(1), 0, dp(1));
        row.addView(labelView(name), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        row.addView(new View(getContext()), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView detail = labelView(description);
        detail.setTextColor(Theme.TERTIARY_TEXT_COLOR);
        detail.setGravity(Gravity.RIGHT);
        row.addView(detail, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        guide.addView(row, rowParams());
    }

    private static String modeName(SizeSpec.Mode mode) {
        return switch (mode) {
            case FIXED -> "fixed";
            case WRAP_CONTENT -> "wrap";
            case MATCH_PARENT -> "match";
        };
    }

    private static SizeSpec.Mode modeOf(String raw) {
        return switch (raw) {
            case "fixed" -> SizeSpec.Mode.FIXED;
            case "match" -> SizeSpec.Mode.MATCH_PARENT;
            default -> SizeSpec.Mode.WRAP_CONTENT;
        };
    }

    private void saveDraft() {
        if (draft == null) {
            return;
        }
        if (!validationErrors.isEmpty()) {
            MusicHud.getLogger(HudLayoutEditorView.class).warn(
                    "HUD layout has {} error(s), not saving the draft: {}",
                    validationErrors.size(), validationErrors.getFirst());
            scene.refreshStyle();
            return;
        }
        HudPresetRepository.save(ClientConfig.getInstance().getActiveLayout(), draft);
    }

    private void addReadOnlyRow(String key, java.util.function.Supplier<String> value,
                                java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView keyView = propertyLabel(key);
        TextView valueView = new TextView(getContext());
        valueView.setText(value.get());
        valueView.setTextSize(Theme.TEXT_SIZE_NORMAL);
        valueView.setTextColor(Theme.NORMAL_TEXT_COLOR);
        row.addView(keyView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.42f));
        row.addView(valueView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.58f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(2), 0, dp(2));
        registerInspectorRow(row, params, visible, () -> valueView.setText(value.get()));
    }

    private void addCurrentStateRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView keyView = propertyLabel("state");
        currentStateView = new TextView(getContext());
        currentStateView.setTextSize(Theme.TEXT_SIZE_NORMAL);
        row.addView(keyView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.42f));
        row.addView(currentStateView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.58f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(2), 0, dp(2));
        registerInspectorRow(row, params, SHOW_ALWAYS, this::updateCurrentState);
    }

    private void updateCurrentState() {
        if (currentStateView == null) {
            return;
        }
        HudScene.EditorNode node = currentEditorNode();
        boolean visible = node != null && node.visible();
        String text;
        if (visible) {
            text = title("shown");
        } else if (!currentStyle().bool("visible", true)) {
            text = title("hidden");
        } else {
            String visibleWhen = currentStyle().text("visibleWhen");
            if (visibleWhen != null && !visibleWhen.isBlank()) {
                text = title("condition");
            } else {
                text = title("ancestor");
            }
        }
        if (measuredWidthLabel != null && measuredHeightLabel != null && draft != null) {
            float scale = draft.scale() * appliedMultiplier;
            int width = node == null || scale <= 0 ? 0 : Math.round(node.width() / scale * 10f);
            int height = node == null || scale <= 0 ? 0 : Math.round(node.height() / scale * 10f);
            if (lastWidthTenths != width) {
                measuredWidthLabel.setText(width <= 0 ? "" : trim(width / 10f) + "du");
                lastWidthTenths = width;
            }
            if (lastHeightTenths != height) {
                measuredHeightLabel.setText(height <= 0 ? "" : trim(height / 10f) + "du");
                lastHeightTenths = height;
            }
        }
        if (!text.contentEquals(currentStateView.getText())) {
            currentStateView.setText(text);
        }
        currentStateView.setTextColor(visible ? Theme.NORMAL_TEXT_COLOR : Theme.TERTIARY_TEXT_COLOR);
    }

    private HudScene.EditorNode currentEditorNode() {
        if (snapshot == null || selectedId == null) {
            return null;
        }
        for (HudScene.EditorNode node : snapshot.nodes()) {
            if (node.id().equals(selectedId)) {
                return node;
            }
        }
        return null;
    }

    private static NodeDoc findNode(NodeDoc node, String id) {
        if (node.id().equals(id)) {
            return node;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                NodeDoc found = findNode(child, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private String formatValue(Object value) {
        if (value instanceof Length length) {
            return formatLength(length);
        }
        if (value instanceof InsetsDoc(Length left, Length top, Length right, Length bottom)) {
            return "[" + formatLength(left) + ", " + formatLength(top) + ", "
                    + formatLength(right) + ", " + formatLength(bottom) + "]";
        }
        if (value instanceof SizeDoc size) {
            String mode = size.mode().name().toLowerCase(Locale.ROOT);
            return size.value() == null ? mode : mode + " " + formatLength(size.value());
        }
        if (value instanceof RadiusDoc radius) {
            if (radius instanceof RadiusDoc.Auto) {
                return "auto";
            }
            if (radius instanceof RadiusDoc.Percent percent) {
                return trim(percent.percent()) + "%";
            }
            return Arrays.toString(Arrays.stream(radius.values()).map(HudLayoutEditorView::formatCorner).toArray());
        }
        if (value instanceof Enum<?> constant) {
            return constant.name().toLowerCase(Locale.ROOT);
        }
        return String.valueOf(value);
    }

    private static String formatCorner(RadiusDoc.Value corner) {
        return trim(corner.amount()) + (corner.percent() ? "%" : "");
    }

    private static String formatLength(Length length) {
        return trim(length.value()) + (length.unit() == Length.Unit.PX ? "px" : "du");
    }

    private static String trim(float value) {
        if (Float.isFinite(value) && Math.abs(value) >= 0.001f && Math.abs(value) < 10000f) {
            float rounded = Math.round(value * 10000f) / 10000f;
            if (Math.abs(rounded - value) <= Math.ulp(value)) {
                value = rounded;
            }
        }
        return value == Math.rint(value) ? Integer.toString((int) value) : Float.toString(value);
    }

    private TextView textButton(Context context, String text, InsetBackgroundFactory ghost) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.NORMAL_TEXT_COLOR);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setPadding(dp(12), 0, dp(12), 0);
        ghost.applyBackgroundTo(view);
        return view;
    }

    private TextView chip(String label, Runnable action) {
        TextView view = textButton(getContext(), label, ghostBackground);
        view.setPadding(dp(8), dp(3), dp(8), dp(3));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params.setMargins(0, 0, dp(4), dp(4));
        view.setLayoutParams(params);
        if (action != null) {
            view.setOnClickListener(v -> action.run());
        } else {
            view.setClickable(false);
            view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        }
        return view;
    }

    private static float guiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 1f;
        }
        return (float) minecraft.getWindow().getGuiScale();
    }

    private static int guiWidth() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledWidth();
    }

    private static int guiHeight() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledHeight();
    }
}
