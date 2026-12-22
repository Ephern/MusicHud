package indi.etern.musichud.client.ui.screen;

import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.core.Choreographer;
import icyllis.modernui.core.Context;
import icyllis.modernui.fragment.Fragment;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ScreenCallback;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.util.DataSet;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.MinecraftBackgroundView;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.options.SignedIntegerOption;
import indi.etern.musichud.client.ui.hud.HudEditOverlayView;
import indi.etern.musichud.client.ui.hud.editor.HudEditorPanelHost;
import indi.etern.musichud.client.ui.hud.editor.HudEditorWidgets;
import indi.etern.musichud.client.ui.hud.editor.HudLayoutEditorView;
import indi.etern.musichud.client.ui.hud.editor.PresetBrowser;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.ui.render.gpu.HudEditorBackground;
import indi.etern.musichud.client.ui.render.gpu.PublishedSceneTexture;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import indi.etern.musichud.client.utils.ui.SpringValue;
import indi.etern.musichud.interfaces.ClientConfig;
import lombok.NonNull;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.NotNull;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Main fragment of {@link HudConfigScreen}
 */
public class HudConfigFragment extends Fragment implements ScreenCallback, HudPreviewHost,
        HudEditorPanelHost {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final int PANEL_SLIDE_MS = 220;
    private static final int EDITOR_PANEL_DIVISOR = 5;
    private static final float PANEL_TRANSITION_SECONDS = PANEL_SLIDE_MS / 1000f;
    private static final float PANEL_VALUE_EPSILON = 0.001f;
    private static final float PANEL_VELOCITY_EPSILON = 0.01f;
    private static final float DOCK_RESPONSE_SECONDS = 0.5f;
    private static final float DOCK_DAMPING = 1f;
    private static final float DOCK_SETTLE_POSITION = 0.5f;
    private static final float DOCK_SETTLE_VELOCITY = 5f;
    /** ModernUI's RenderProperties applies XY translation twice. */
    private static final float TRANSLATION_SCALE = 0.5f;
    private final HudScene hudScene = HudScene.getInstance();
    private final int MARGIN = 24;
    private final SpringValue panelDockSpring = new SpringValue(DOCK_RESPONSE_SECONDS, DOCK_DAMPING);
    private final Choreographer.FrameCallback panelDockFrame = this::advancePanelDock;
    private final SpringValue panelContentSpring = new SpringValue(PANEL_TRANSITION_SECONDS, 1f);
    private final Choreographer.FrameCallback panelContentFrame = this::advancePanelContentSlide;
    private final SpringValue dimSpring = new SpringValue(PANEL_TRANSITION_SECONDS, 1f);
    private final Choreographer.FrameCallback dimFrame = this::advanceDim;
    private final SpringValue inspectorSpring = new SpringValue(PANEL_TRANSITION_SECONDS, 1f);
    private final Choreographer.FrameCallback inspectorFrame = this::advanceInspectorSlide;

    final PublishedSceneTexture background = new PublishedSceneTexture();
    private FrameLayout root;
    volatile HudScene.RenderedRoot capturedRoot;
    private HudEditOverlayView overlay;
    private MaxHeightScrollView panel;
    private LinearLayout configContent;
    private FrameLayout.LayoutParams panelParams;
    private boolean panelDockAnimating;
    private boolean panelDockInitialized;
    private float panelDockTargetX;
    private volatile HudLayoutEditorView editor;
    private boolean editing;
    private RectF editorExitHudGui;
    private boolean reloadPending;
    volatile float editorDim;
    private boolean dimAnimating;
    private boolean inspectorAnimating;
    private MaxHeightScrollView inspectorAnimView;
    private float inspectorTargetX;
    private boolean inspectorRemoveOnSettle;
    private int configScroll;
    private FrameLayout railPages;
    private Object railSlideToken;
    private View railOutgoing;
    private View railIncoming;
    private float railDistance;
    private boolean railAnimating;
    private LinearLayout editorStructureContent;
    private MaxHeightScrollView inspectorPanel;
    private LinearLayout editorInspectorContent;
    private int margin;

    private SignedIntegerOption offsetXOption;
    private SignedIntegerOption offsetYOption;
    private PresetBrowser presets;

    private static void applyLayoutTransitionWithChildren(LinearLayout layoutCategory) {
        applyLayoutTransition(layoutCategory);
        int childCount = layoutCategory.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = layoutCategory.getChildAt(i);
            if (child instanceof ViewGroup viewGroup) {
                applyLayoutTransition(viewGroup);
            }
        }
    }

    private static void applyLayoutTransition(ViewGroup view) {
        LayoutTransition transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        transition.disableTransitionType(LayoutTransition.CHANGE_APPEARING);
        transition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
        transition.disableTransitionType(LayoutTransition.APPEARING);
        transition.disableTransitionType(LayoutTransition.DISAPPEARING);
        view.setLayoutTransition(transition);
    }

    private static int windowWidth() {
        return Minecraft.getInstance().getWindow().getWidth();
    }

    private static int windowHeight() {
        return Minecraft.getInstance().getWindow().getHeight();
    }

    private static boolean intersects(RectF a, float left, float top, float right, float bottom) {
        return a.left < right && a.right > left && a.top < bottom && a.bottom > top;
    }

    @Override
    public boolean hasDefaultBackground() {
        return false;
    }

    @Override
    public boolean shouldBlurBackground() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable DataSet savedInstanceState) {
        Context context = requireContext();
        root = new FrameLayout(context);
        HudEditorBackground.attach(background);
        root.addView(new MinecraftBackgroundView(context, background, false),
                new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        margin = root.dp(MARGIN);

        overlay = new HudEditOverlayView(context, () -> capturedRoot);
        overlay.setOnConfigChanged(this::onHudConfigChanged);
        root.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        panel = buildPanel(context);
        overlay.setPresets(presets);
        panelDockInitialized = false;
        panelParams = new FrameLayout.LayoutParams(editorPanelWidth(), MATCH_PARENT);
        panelParams.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        panelParams.leftMargin = margin;
        panelParams.topMargin = panelParams.bottomMargin = margin;
        root.addView(panel, panelParams);

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> onRootSizeChanged());
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updatePanelPosition());
        root.post(this::updatePanelPosition);
        FrameLayout owner = root;
        hudScene.setPresetReloadCallback(() -> owner.post(() -> {
            if (root != owner || !owner.isAttachedToWindow()) return;
            if (editor != null) {
                reloadPending = true;
                editor.onPresetsReloaded();
            } else {
                reloadPresets();
                onHudConfigChanged();
            }
        }));

        return root;
    }

    @Override
    public void onDetach() {
        HudEditorBackground.detach(background);
        hudScene.setPresetReloadCallback(null);
        stopPanelDockAnimation();
        finishRailSlide();
        stopDimAnimation();
        stopInspectorAnimation();
        editorDim = 0;
        if (editor != null) {
            editor.cancel();
            editor = null;
            hudScene.setScreenOwnedPreview(false);
        }
        editing = false;
        if (reloadPending) hudScene.refreshStyle();
        reloadPending = false;
        if (presets != null) {
            presets.flushPendingSave();
        }
        clientConfig.save();
        super.onDetach();
    }

    private void onRootSizeChanged() {
        if (root == null || panel == null) {
            return;
        }
        margin = root.dp(MARGIN);
        int maxHeight = Math.max(0, root.getHeight() - 2 * margin);
        panel.setMaxHeight(maxHeight);
        panel.requestLayout();
        if (inspectorPanel != null) {
            inspectorPanel.setMaxHeight(maxHeight);
            ViewGroup.LayoutParams inspectorParams = inspectorPanel.getLayoutParams();
            if (inspectorParams != null) {
                inspectorParams.width = editorPanelWidth();
                inspectorParams.height = MATCH_PARENT;
                if (inspectorParams instanceof FrameLayout.LayoutParams frameParams) {
                    frameParams.topMargin = margin;
                    frameParams.bottomMargin = margin;
                }
            }
            inspectorPanel.requestLayout();
        }
        if (editing) {
            if (editorExitHudGui != null) {
                updatePanelPosition(editorExitHudGui);
            } else {
                applyDock(Gravity.LEFT, margin, editorPanelWidth(), true);
            }
        } else {
            updatePanelPosition();
        }
    }

    private MaxHeightScrollView buildPanel(Context context) {
        MaxHeightScrollView panel = createPanel(context);
        configContent = createPanelContent(context, panel);
        railPages = new FrameLayout(context) {
            @Override
            public boolean onInterceptTouchEvent(@NotNull MotionEvent event) {
                return railSlideToken != null || super.onInterceptTouchEvent(event);
            }
        };
        panel.addView(railPages, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        railPages.addView(configContent, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout content = configContent;

        TextView title = new TextView(context);
        title.setText(I18n.get(MusicHud.MOD_ID + ".config.hudScreenTitle"));
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setPadding(0, panel.dp(4), 0, panel.dp(4));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        titleParams.setMargins(0, 0, 0, panel.dp(4));
        content.addView(title, titleParams);

        presets = new PresetBrowser(content, this::openEditor, this::onGeometryChanged);

        var layoutCategory = new LinearLayout(context);
        layoutCategory.setOrientation(LinearLayout.VERTICAL);
        layoutCategory.addView(new HudEditorWidgets(content).category(
                I18n.get(MusicHud.MOD_ID + ".config.category.position")));
        buildLayoutOptions(context, layoutCategory);
        content.addView(layoutCategory);

        var behaviorCategory = new LinearLayout(context);
        behaviorCategory.setOrientation(LinearLayout.VERTICAL);
        behaviorCategory.addView(new HudEditorWidgets(content).category(
                I18n.get(MusicHud.MOD_ID + ".config.category.hudBehavior")));
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enableHud"),
                clientConfig::getEnableHud,
                clientConfig::setEnableHud)
                .setDefaultValue(clientConfig.getDefaultEnableHud())
                .create(behaviorCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.autoHide"),
                clientConfig::getHideHudWhenNotPlaying,
                clientConfig::setHideHudWhenNotPlaying)
                .setDefaultValue(clientConfig.getDefaultHideHudWhenNotPlaying())
                .create(behaviorCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.hudOnTop"),
                clientConfig::getHudOnTop,
                clientConfig::setHudOnTop)
                .setDefaultValue(clientConfig.getDefaultHudOnTop())
                .create(behaviorCategory);
        for (int i = 1; i < behaviorCategory.getChildCount(); i++) {
            if (behaviorCategory.getChildAt(i) instanceof LinearLayout option)
                HudEditorWidgets.styleOption(option);
        }
        content.addView(behaviorCategory);

        panel.post(() -> {
            applyLayoutTransition(content);
            applyLayoutTransitionWithChildren(layoutCategory);
            applyLayoutTransitionWithChildren(behaviorCategory);
        });

        return panel;
    }

    private void alignment(LinearLayout category, boolean vertical, Enum<?>[] values, int selected,
                           java.util.function.Consumer<String> setter) {
        HudEditorWidgets widgets = new HudEditorWidgets(category);
        LinearLayout row = widgets.toolbarRow(category);
        String key = vertical ? "verticalAlign" : "horizontalAlign";
        row.addView(widgets.labelView(I18n.get("music_hud.config.layout." + key)),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        SegmentedBar bar = new SegmentedBar(category.getContext(), true);
        String[] positions = {"start", "center", "end"};
        for (int i = 0; i < values.length; i++) {
            String icon = "/assets/music_hud/textures/gui/icons/align_" +
                    (vertical ? "vertical" : "horizontal") + "_justify_" + positions[i] + ".png";
            bar.addItem(new SegmentedBar.Item(values[i].name(), null, icon, values[i].toString()));
        }
        bar.setSelectedIndex(selected, false);
        bar.setOnItemSelectedListener((value, index) -> {
            setter.accept(value);
            onLayoutOptionChanged();
        });
        row.addView(bar, HudEditorWidgets.actionParams(bar,
                bar.dp(3 * SegmentedBar.COMPACT_WIDTH_DP), bar.dp(SegmentedBar.COMPACT_HEIGHT_DP)));
    }

    private void buildLayoutOptions(Context context, LinearLayout category) {
        alignment(category, true, VerticalAlign.values(), VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()).ordinal(),
                clientConfig::setHudVerticalPosition);
        alignment(category, false, HorizontalAlign.values(), HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()).ordinal(),
                clientConfig::setHudHorizontalPosition);

        offsetXOption = new SignedIntegerOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.offsetX"),
                clientConfig::getHudOffsetX,
                clientConfig::setHudOffsetX);
        offsetXOption.setRange(-1920, 1920)
                .setDefaultValue(clientConfig.getDefaultHudOffsetX())
                .setLiveUpdate(true)
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);
        HudEditorWidgets.styleOption((LinearLayout) category.getChildAt(category.getChildCount() - 1));

        offsetYOption = new SignedIntegerOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.offsetY"),
                clientConfig::getHudOffsetY,
                clientConfig::setHudOffsetY);
        offsetYOption.setRange(-1920, 1920)
                .setDefaultValue(clientConfig.getDefaultHudOffsetY())
                .setLiveUpdate(true)
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);
        HudEditorWidgets.styleOption((LinearLayout) category.getChildAt(category.getChildCount() - 1));

    }

    private void reloadPresets() {
        var repository = new HudPresetRepository();
        hudScene.refreshStyle(repository);
        presets.refresh(repository);
    }

    private void openEditor() {
        if (editor != null || root == null || !root.isAttachedToWindow() || !presets.canEdit()) {
            return;
        }
        presets.flushPendingSave();
        Context context = requireContext();
        editing = true;
        editorExitHudGui = null;
        configScroll = panel.getScrollY();
        animateDim(1f);
        editorStructureContent = createPanelContent(context, panel);
        applyDock(Gravity.LEFT, margin, editorPanelWidth(), true);
        slideContent(configContent, editorStructureContent, 1, 0);

        // Inspector rail: same size, slides in from the right edge.
        editorInspectorContent = createPanelContent(context, panel);
        inspectorPanel = createPanel(context);
        inspectorPanel.addView(editorInspectorContent,
                new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        FrameLayout.LayoutParams inspectorParams =
                new FrameLayout.LayoutParams(editorPanelWidth(), MATCH_PARENT);
        inspectorParams.gravity = Gravity.CENTER_VERTICAL | Gravity.RIGHT;
        inspectorParams.rightMargin = margin;
        inspectorParams.topMargin = margin;
        inspectorParams.bottomMargin = margin;
        root.addView(inspectorPanel, inspectorParams);
        float slideDistance = editorPanelWidth();
        inspectorPanel.setTranslationX(slideDistance);
        inspectorPanel.post(() -> {
            MaxHeightScrollView inspector = inspectorPanel;
            if (inspector == null) {
                return;
            }
            animateInspectorTo(inspector, 0f, false);
        });

        // Canvas goes behind the rails so both panels stay on top.
        editor = new HudLayoutEditorView(context, hudScene, this::closeEditor, this);
        root.addView(editor, root.indexOfChild(overlay) + 1, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        editor.prime();
        capturedRoot = null;
        overlay.setVisibility(View.GONE);
        hudScene.setScreenOwnedPreview(true);
    }

    /** Keep both pages in the same clipped rail during the slide, each at its own scroll offset. */
    private void slideContent(View outgoing, View incoming, int direction, int targetScroll) {
        finishRailSlide();
        View focus = outgoing.findFocus();
        if (focus != null) focus.clearFocus();
        int previous = panel.getScrollY();
        float distance = direction * editorPanelWidth();
        incoming.setTranslationX(distance);
        incoming.setTranslationY(0);
        railPages.addView(incoming, MATCH_PARENT, WRAP_CONTENT);
        Object token = new Object();
        railSlideToken = token;
        railOutgoing = outgoing;
        railIncoming = incoming;
        railDistance = distance;
        OneShotPreDrawListener.add(railPages, () -> {
            if (railSlideToken != token) return;
            panel.scrollTo(0, Math.clamp(incoming.getHeight() - panel.getHeight(), 0, targetScroll));
            outgoing.setTranslationY(panel.getScrollY() - previous);
            railAnimating = true;
            panelContentSpring.set(0f, 0f, 1f, MuiModApi.getFrameTimeNanos());
            Choreographer.getInstance().postFrameCallback(panelContentFrame);
        });
    }

    private void advancePanelContentSlide(Choreographer choreographer, long frameTimeNanos) {
        if (!railAnimating || railSlideToken == null) {
            return;
        }
        panelContentSpring.update(frameTimeNanos);
        float fraction = Math.clamp(panelContentSpring.getValue(), 0f, 1f);
        if (railIncoming != null) {
            railIncoming.setTranslationX(railDistance * (1f - fraction));
        }
        if (railOutgoing != null) {
            railOutgoing.setTranslationX(-railDistance * fraction);
        }
        if (panelContentSpring.isSettled(PANEL_VALUE_EPSILON, PANEL_VELOCITY_EPSILON)) {
            finishRailSlide();
        } else {
            choreographer.postFrameCallback(panelContentFrame);
        }
    }

    private void finishRailSlide() {
        if (railSlideToken == null) {
            return;
        }
        railSlideToken = null;
        if (railAnimating) {
            railAnimating = false;
            Choreographer.getInstance().removeFrameCallback(panelContentFrame);
        }
        View outgoing = railOutgoing;
        View incoming = railIncoming;
        railOutgoing = null;
        railIncoming = null;
        if (incoming != null) {
            incoming.setTranslationX(0f);
        }
        if (outgoing != null) {
            railPages.removeView(outgoing);
            outgoing.setTranslationX(0f);
            outgoing.setTranslationY(0f);
        }
    }

    private void animateDim(float target) {
        long now = MuiModApi.getFrameTimeNanos();
        if (!dimAnimating) {
            dimAnimating = true;
            dimSpring.set(editorDim, 0f, target, now);
            Choreographer.getInstance().postFrameCallback(dimFrame);
        } else {
            dimSpring.setTarget(target, now);
        }
    }

    private void advanceDim(Choreographer choreographer, long frameTimeNanos) {
        if (!dimAnimating) {
            return;
        }
        dimSpring.update(frameTimeNanos);
        editorDim = Math.clamp(dimSpring.getValue(), 0f, 1f);
        if (dimSpring.isSettled(PANEL_VALUE_EPSILON, PANEL_VELOCITY_EPSILON)) {
            dimAnimating = false;
            editorDim = Math.clamp(dimSpring.getTarget(), 0f, 1f);
            dimSpring.jumpTo(editorDim);
        } else {
            choreographer.postFrameCallback(dimFrame);
        }
    }

    private void stopDimAnimation() {
        if (!dimAnimating) {
            return;
        }
        dimAnimating = false;
        Choreographer.getInstance().removeFrameCallback(dimFrame);
    }

    @Override
    public void beginEditorExit(HudPresetRepository repository, RectF finalHudGuiRect) {
        // Return both rails while the viewport is moving back to its HUD placement.
        editorExitHudGui = finalHudGuiRect;
        animateDim(0f);
        hideInspectorPanel();
        presets.refresh(repository);
        slideContent(editorStructureContent, configContent, -1, configScroll);
        updatePanelPosition(finalHudGuiRect);
    }

    private void closeEditor() {
        if (editor == null) {
            return;
        }
        editing = false;
        editorExitHudGui = null;
        HudLayoutEditorView view = editor;
        editor = null;
        root.removeView(view);
        editorStructureContent = null;
        overlay.setVisibility(View.VISIBLE);
        hudScene.setScreenOwnedPreview(false);
        if (reloadPending) {
            reloadPending = false;
            reloadPresets();
        }
        updatePanelPosition();
        onHudConfigChanged();
    }

    private void hideInspectorPanel() {
        MaxHeightScrollView inspector = inspectorPanel;
        if (inspector == null) {
            return;
        }
        inspectorPanel = null;
        editorInspectorContent = null;
        float target = inspector.getWidth() > 0 ? inspector.getWidth() : editorPanelWidth();
        animateInspectorTo(inspector, target, true);
    }

    private void animateInspectorTo(MaxHeightScrollView view, float targetX, boolean removeOnSettle) {
        if (inspectorAnimating && inspectorAnimView != view) {
            finishInspectorAnimation();
        }
        long now = MuiModApi.getFrameTimeNanos();
        inspectorAnimView = view;
        inspectorTargetX = targetX;
        inspectorRemoveOnSettle = removeOnSettle;
        if (!inspectorAnimating) {
            inspectorAnimating = true;
            inspectorSpring.set(view.getTranslationX(), 0f, targetX, now);
            Choreographer.getInstance().postFrameCallback(inspectorFrame);
        } else {
            inspectorSpring.setTarget(targetX, now);
        }
    }

    private void advanceInspectorSlide(Choreographer choreographer, long frameTimeNanos) {
        if (!inspectorAnimating) {
            return;
        }
        MaxHeightScrollView view = inspectorAnimView;
        if (view == null) {
            stopInspectorAnimation();
            return;
        }
        inspectorSpring.update(frameTimeNanos);
        view.setTranslationX(inspectorSpring.getValue());
        if (inspectorSpring.isSettled(DOCK_SETTLE_POSITION, DOCK_SETTLE_VELOCITY)) {
            float target = inspectorTargetX;
            boolean remove = inspectorRemoveOnSettle;
            inspectorAnimating = false;
            inspectorAnimView = null;
            inspectorSpring.jumpTo(target);
            if (remove) {
                if (root != null) {
                    root.removeView(view);
                }
            } else {
                view.setTranslationX(target);
            }
        } else {
            choreographer.postFrameCallback(inspectorFrame);
        }
    }

    private void finishInspectorAnimation() {
        if (!inspectorAnimating) {
            return;
        }
        MaxHeightScrollView view = inspectorAnimView;
        float target = inspectorTargetX;
        boolean remove = inspectorRemoveOnSettle;
        stopInspectorAnimation();
        if (view == null) {
            return;
        }
        if (remove) {
            if (root != null) {
                root.removeView(view);
            }
        } else {
            view.setTranslationX(target);
        }
    }

    private void stopInspectorAnimation() {
        if (!inspectorAnimating) {
            return;
        }
        inspectorAnimating = false;
        inspectorAnimView = null;
        Choreographer.getInstance().removeFrameCallback(inspectorFrame);
    }

    private MaxHeightScrollView createPanel(Context context) {
        MaxHeightScrollView panel = new MaxHeightScrollView(context);
        panel.setMaxHeight(Math.max(0, windowHeight() - 2 * margin));
        panel.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        PanelStyle.factory(panel, 0.7, 0.1,
                        panel.dp(12), null, InsetBackgroundFactory.BackdropBlur.UI_LAYER)
                .applyBackgroundTo(panel);
        return panel;
    }

    private static LinearLayout createPanelContent(Context context, MaxHeightScrollView panel) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(panel.dp(16), panel.dp(12), panel.dp(16), panel.dp(24));
        return content;
    }

    @Override
    public LinearLayout structureContainer() {
        return editorStructureContent;
    }

    @Override
    public LinearLayout inspectorContainer() {
        return editorInspectorContent;
    }

    @Override
    public void setPanelDragLocked(boolean locked) {
        if (panel != null) {
            panel.setDragLocked(locked);
        }
    }

    @Override
    public void invalidateRails() {
        if (panel != null) {
            panel.invalidate();
        }
        if (inspectorPanel != null) {
            inspectorPanel.invalidate();
        }
    }

    @Override
    public int autoScrollStructure(float rawY) {
        if (!editing || panel == null || panel.getHeight() <= 0) {
            return 0;
        }
        int[] location = new int[2];
        panel.getLocationOnScreen(location);
        float top = location[1];
        float bottom = top + panel.getHeight();
        float zone = Math.min(panel.dp(36), panel.getHeight() * 0.3f);
        if (rawY < top + zone) {
            if (!panel.canScrollVertically(-1)) {
                return 0;
            }
            return scrollPanel(-autoScrollStep(panel, top + zone - rawY, zone));
        }
        if (rawY > bottom - zone) {
            if (!panel.canScrollVertically(1)) {
                return 0;
            }
            return scrollPanel(autoScrollStep(panel, rawY - (bottom - zone), zone));
        }
        return 0;
    }

    private static int autoScrollStep(MaxHeightScrollView panel, float depth, float zone) {
        float strength = Math.clamp(depth / zone, 0f, 1f);
        return Math.max(1, Math.round(panel.dp(10) * strength));
    }

    private int scrollPanel(int dy) {
        int before = panel.getScrollY();
        panel.scrollBy(0, dy);
        return panel.getScrollY() - before;
    }

    @Override
    public RectF canvasRectGui(float guiScale) {
        float scale = guiScale <= 0 ? 1f : guiScale;
        float width = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        float height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        float panelWidth = editorPanelWidth() / scale;
        float edge = margin / scale;
        float gap = root == null ? 8f : root.dp(8) / scale;
        float left = edge + panelWidth + gap;
        float right = width - edge - (inspectorPanel != null ? panelWidth + gap : gap);
        return new RectF(left, edge,
                Math.max(left + 1f, right), Math.max(edge + 1f, height - edge));
    }

    @Override
    public boolean ownsHudPreview() {
        return hudScene.isScreenOwnedPreview();
    }

    @Override
    public RectF previewCanvasGui() {
        return editor == null ? null : editor.previewCanvasGui();
    }

    private void onLayoutOptionChanged() {
        hudScene.updateLayoutFromConfig();
        if (overlay != null) {
            overlay.refresh();
        }
        updatePanelPosition();
    }

    /** Width / radius / scale now live in the document; refresh the sibling rows and the overlay. */
    private void onGeometryChanged() {

        if (overlay != null) {
            overlay.refresh();
        }
        updatePanelPosition();
    }

    public boolean handleEditorKeyShortcut(int keyCode, int modifiers, Runnable forward) {
        HudLayoutEditorView current = editor;
        if (current == null || !HudLayoutEditorView.isShortcutKey(keyCode, modifiers)) {
            return false;
        }
        MuiModApi.postToUiThread(() -> {
            HudLayoutEditorView active = editor;
            if (active != null && root != null && root.findFocus() == null
                    && active.handleKeyShortcut(keyCode, modifiers)) {
                return;
            }
            forward.run();
        });
        return true;
    }

    private void onHudConfigChanged() {
        if (offsetXOption != null) offsetXOption.refresh();
        if (offsetYOption != null) offsetYOption.refresh();
        onGeometryChanged();
    }

    private void updatePanelPosition() {
        if (editing) {
            // The editor pins the panel to the left rail until exit starts.
            if (editorExitHudGui != null) {
                updatePanelPosition(editorExitHudGui);
            }
            return;
        }
        if (overlay != null) {
            updatePanelPosition(overlay.getHudGuiRect());
        }
    }

    private void updatePanelPosition(RectF hud) {
        if (root == null || panel == null || panelParams == null || hud == null) {
            return;
        }
        if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            return;
        }
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        RectF hudPx = new RectF(hud.left * scale, hud.top * scale, hud.right * scale, hud.bottom * scale);
        int slack = root.dp(24);
        hudPx.inset(-slack, -slack);

        int screenW = windowWidth();
        int screenH = windowHeight();
        int panelH = panel.getHeight();
        int top = (screenH - panelH) / 2;
        int bottom = top + panelH;

        int width = editorPanelWidth();
        if (!intersects(hudPx, margin, top, margin + width, bottom)) {
            applyDock(Gravity.LEFT, margin, width, true);
            return;
        }
        int rightPos = screenW - margin - width;
        if (!intersects(hudPx, rightPos, top, rightPos + width, bottom)) {
            applyDock(Gravity.RIGHT, margin, width, true);
            return;
        }
        applyDock(panelParams.gravity & Gravity.HORIZONTAL_GRAVITY_MASK, margin, width, true);
    }

    private void applyDock(int side, int leftMargin, int width, boolean animate) {
        boolean dockRight = side == Gravity.RIGHT;
        int gravity = dockRight ? Gravity.CENTER_VERTICAL | Gravity.RIGHT : Gravity.CENTER_VERTICAL | Gravity.LEFT;
        int rightMargin = dockRight ? margin : 0;
        int height = MATCH_PARENT;
        int verticalMargin = margin;
        boolean paramsChanged = !(panelParams.width == width && panelParams.height == height
                && panelParams.gravity == gravity
                && panelParams.leftMargin == leftMargin && panelParams.rightMargin == rightMargin
                && panelParams.topMargin == verticalMargin
                && panelParams.bottomMargin == verticalMargin);
        if (paramsChanged) {
            panelParams.width = width;
            panelParams.height = height;
            panelParams.gravity = gravity;
            panelParams.leftMargin = leftMargin;
            panelParams.rightMargin = rightMargin;
            panelParams.topMargin = verticalMargin;
            panelParams.bottomMargin = verticalMargin;
            panel.requestLayout();
        }
        if (root.getWidth() <= 0) {
            return;
        }
        float targetX = dockRight
                ? root.getWidth() - root.getPaddingRight() - leftMargin - width
                : root.getPaddingLeft() + leftMargin;
        if (!animate || !panelDockInitialized) {
            panelDockInitialized = true;
            panelDockTargetX = targetX;
            stopPanelDockAnimation();
            panelDockSpring.jumpTo(targetX);
            panel.setTranslationX(0f);
            return;
        }
        if (targetX == panelDockTargetX) {
            return;
        }
        long now = MuiModApi.getFrameTimeNanos();
        if (!panelDockAnimating) {
            panelDockAnimating = true;
            panelDockSpring.setTarget(targetX, now);
            Choreographer.getInstance().postFrameCallback(panelDockFrame);
        } else {
            panelDockSpring.setTarget(targetX, now);
        }
        panelDockTargetX = targetX;
        panel.setTranslationX((panelDockSpring.getValue() - targetX) * TRANSLATION_SCALE);
    }

    private void advancePanelDock(Choreographer choreographer, long frameTimeNanos) {
        if (!panelDockAnimating || panel == null) {
            return;
        }
        panelDockSpring.update(frameTimeNanos);
        if (panelDockSpring.isSettled(DOCK_SETTLE_POSITION, DOCK_SETTLE_VELOCITY)) {
            panelDockAnimating = false;
            panelDockSpring.jumpTo(panelDockTargetX);
            panel.setTranslationX(0f);
            return;
        }
        panel.setTranslationX((panelDockSpring.getValue() - panelDockTargetX) * TRANSLATION_SCALE);
        choreographer.postFrameCallback(panelDockFrame);
    }

    private void stopPanelDockAnimation() {
        if (!panelDockAnimating) {
            return;
        }
        panelDockAnimating = false;
        Choreographer.getInstance().removeFrameCallback(panelDockFrame);
    }

    private int editorPanelWidth() {
        int screenW = windowWidth();
        return Math.clamp(screenW - 2L * margin, 0, screenW / EDITOR_PANEL_DIVISOR);
    }

    private static class MaxHeightScrollView extends ScrollView {
        private int maxHeight = Integer.MAX_VALUE;
        private boolean dragLocked;

        MaxHeightScrollView(Context context) {
            super(context);
        }

        void setMaxHeight(int maxHeight) {
            this.maxHeight = maxHeight;
        }

        void setDragLocked(boolean locked) {
            dragLocked = locked;
            if (locked) {
                fling(0);
            }
        }

        @Override
        public boolean onInterceptTouchEvent(@NotNull MotionEvent ev) {
            return !dragLocked && super.onInterceptTouchEvent(ev);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                return;
            }
            int parentSize = MeasureSpec.getSize(heightMeasureSpec);
            int capped = Math.min(parentSize > 0 ? parentSize : maxHeight, maxHeight);
            super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(capped, MeasureSpec.AT_MOST));
        }
    }
}
