package indi.etern.musichud.client.ui.screen;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.annotation.Nullable;
import icyllis.modernui.core.Context;
import icyllis.modernui.fragment.Fragment;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.mc.ScreenCallback;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.util.DataSet;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.options.AdaptiveFloatOption;
import indi.etern.musichud.client.ui.components.options.SignedIntegerOption;
import indi.etern.musichud.client.ui.hud.HudEditOverlayView;
import indi.etern.musichud.client.ui.hud.editor.HudEditorPanelHost;
import indi.etern.musichud.client.ui.hud.editor.HudLayoutEditorView;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import indi.etern.musichud.interfaces.ClientConfig;
import lombok.NonNull;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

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
    private final HudScene hudScene = HudScene.getInstance();
    private final int MARGIN = 24;

    private FrameLayout root;
    private HudEditOverlayView overlay;
    private MaxHeightScrollView panel;
    private LinearLayout configContent;
    private FrameLayout.LayoutParams panelParams;
    private HudLayoutEditorView editor;
    private boolean editing;
    private LinearLayout editorStructureContent;
    private MaxHeightScrollView inspectorPanel;
    private LinearLayout editorInspectorContent;
    private int margin;

    private SignedIntegerOption offsetXOption;
    private SignedIntegerOption offsetYOption;
    private AdaptiveFloatOption scaleOption;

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
        margin = root.dp(MARGIN);

        overlay = new HudEditOverlayView(context);
        overlay.setOnConfigChanged(this::onHudConfigChanged);
        root.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        panel = buildPanel(context);
        panelParams = new FrameLayout.LayoutParams(panelWidth(4), WRAP_CONTENT);
        panelParams.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        panelParams.leftMargin = margin;
        root.addView(panel, panelParams);

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> onRootSizeChanged());
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updatePanelPosition());
        root.post(this::updatePanelPosition);

        root.post(() -> applyLayoutTransition(root));
        return root;
    }

    @Override
    public void onDetach() {
        if (editor != null) {
            editor.cancel();
            editor = null;
            hudScene.setScreenOwnedPreview(false);
        }
        editing = false;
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
            applyDock(Gravity.LEFT, margin, editorPanelWidth(), true);
        } else {
            updatePanelPosition();
        }
    }

    private MaxHeightScrollView buildPanel(Context context) {
        MaxHeightScrollView panel = createPanel(context);
        configContent = createPanelContent(context, panel);
        panel.addView(configContent, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout content = configContent;

        TextView title = new TextView(context);
        title.setText(I18n.get(MusicHud.MOD_ID + ".config.hudScreenTitle"));
        title.setTextSize(Theme.TEXT_SIZE_LARGER);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        titleParams.setMargins(0, 0, 0, panel.dp(8));
        content.addView(title, titleParams);

        var layoutCategory = PreferencesFragment.createCategoryList(content,
                I18n.get(MusicHud.MOD_ID + ".config.category.layout"));
        layoutCategory.setPadding(0, 0, 0, 0);
        layoutCategory.setBackground(null);
        buildLayoutOptions(context, layoutCategory);
        content.addView(layoutCategory);

        var behaviorCategory = PreferencesFragment.createCategoryList(content,
                I18n.get(MusicHud.MOD_ID + ".config.category.hudBehavior"));
        behaviorCategory.setPadding(0, 0, 0, 0);
        behaviorCategory.setBackground(null);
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
        content.addView(behaviorCategory);

        panel.post(() -> {
            applyLayoutTransition(panel);
            applyLayoutTransition(content);
            applyLayoutTransitionWithChildren(layoutCategory);
            applyLayoutTransitionWithChildren(behaviorCategory);
        });

        return panel;
    }

    private void buildLayoutOptions(Context context, ViewGroup category) {
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.verticalAlign"),
                VerticalAlign.values(),
                VerticalAlign::ordinal,
                () -> VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()),
                (vp) -> clientConfig.setHudVerticalPosition(vp.name()))
                .setDefaultValue(VerticalAlign.valueOf(clientConfig.getDefaultHudVerticalPosition()))
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.horizontalAlign"),
                HorizontalAlign.values(),
                HorizontalAlign::ordinal,
                () -> HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                (hp) -> clientConfig.setHudHorizontalPosition(hp.name()))
                .setDefaultValue(HorizontalAlign.valueOf(clientConfig.getDefaultHudHorizontalPosition()))
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);

        offsetXOption = new SignedIntegerOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.offsetX"),
                clientConfig::getHudOffsetX,
                clientConfig::setHudOffsetX);
        offsetXOption.setRange(-1920, 1920)
                .setDefaultValue(clientConfig.getDefaultHudOffsetX())
                .setLiveUpdate(true)
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);

        offsetYOption = new SignedIntegerOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.offsetY"),
                clientConfig::getHudOffsetY,
                clientConfig::setHudOffsetY);
        offsetYOption.setRange(-1920, 1920)
                .setDefaultValue(clientConfig.getDefaultHudOffsetY())
                .setLiveUpdate(true)
                .setOnChanged(this::onLayoutOptionChanged)
                .create(category);

        scaleOption = new AdaptiveFloatOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.layout.hudScale"),
                () -> (double) hudScene.layoutScale(),
                value -> hudScene.setLayoutScale(value.floatValue()));
        scaleOption.setRange(0.4, 6.4, 20)
                .setDefaultValue(clientConfig.getDefaultHudHeight() / 40.0)
                .setLiveUpdate(true)
                .setOnChanged(this::onGeometryChanged)
                .create(category);

        Button editButton = new Button(context);
        editButton.setText(I18n.get(MusicHud.MOD_ID + ".config.layout.editor.open"));
        editButton.setOnClickListener(v -> root.post(this::openEditor));
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        editParams.setMargins(0, category.dp(8), 0, 0);
        category.addView(editButton, editParams);
    }

    private void openEditor() {
        if (editor != null || root == null || !root.isAttachedToWindow()) {
            return;
        }
        Context context = requireContext();
        editing = true;
        // The config panel itself becomes the structure rail; the rows are swapped, not hidden.
        if (configContent != null) {
            panel.removeView(configContent);
        }
        editorStructureContent = createPanelContent(context, panel);
        panel.addView(editorStructureContent, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        applyDock(Gravity.LEFT, margin, editorPanelWidth(), true);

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
            ObjectAnimator slideIn = ObjectAnimator.ofFloat(inspector, View.TRANSLATION_X,
                    slideDistance, 0f);
            slideIn.setDuration(PANEL_SLIDE_MS);
            slideIn.setInterpolator(Easing.EASE_OUT_QUAD);
            slideIn.start();
        });

        // Canvas goes behind the rails so both panels stay on top.
        editor = new HudLayoutEditorView(context, hudScene, this::closeEditor, this);
        root.addView(editor, 1, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        editor.prime();
        overlay.setVisibility(View.GONE);
        hudScene.setScreenOwnedPreview(true);
    }

    private void closeEditor() {
        if (editor == null) {
            return;
        }
        editing = false;
        HudLayoutEditorView view = editor;
        editor = null;
        root.removeView(view);
        hideInspectorPanel();
        if (editorStructureContent != null) {
            panel.removeView(editorStructureContent);
            editorStructureContent = null;
        }
        if (configContent != null && configContent.getParent() == null) {
            panel.addView(configContent, 0, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        overlay.setVisibility(View.VISIBLE);
        hudScene.setScreenOwnedPreview(false);
        hudScene.refreshStyle();
        // Leave the full-height editor rail before the normal dock pass re-evaluates placement.
        applyDock(Gravity.LEFT, margin, panelWidth(4), false);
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
        ObjectAnimator slideOut = ObjectAnimator.ofFloat(inspector, View.TRANSLATION_X,
                inspector.getTranslationX(), inspector.getWidth());
        slideOut.setDuration(PANEL_SLIDE_MS);
        slideOut.setInterpolator(Easing.EASE_IN_QUAD);
        slideOut.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                root.removeView(inspector);
            }
        });
        slideOut.start();
    }

    private MaxHeightScrollView createPanel(Context context) {
        MaxHeightScrollView panel = new MaxHeightScrollView(context);
        panel.setMaxHeight(Math.max(0, windowHeight() - 2 * margin));
        panel.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        PanelStyle.factory(panel, 0.7, 0.1,
                        panel.dp(12), null, InsetBackgroundFactory.BackdropBlur.SCREEN)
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
        return editor != null;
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
        if (scaleOption != null) scaleOption.refresh();
        if (overlay != null) {
            overlay.refresh();
        }
        updatePanelPosition();
    }

    private void onHudConfigChanged() {
        if (offsetXOption != null) offsetXOption.refresh();
        if (offsetYOption != null) offsetYOption.refresh();
        onGeometryChanged();
    }

    private void updatePanelPosition() {
        if (root == null || panel == null || panelParams == null) {
            return;
        }
        if (editing) {
            // The editor pins the panel to the left rail; docking resumes after it closes.
            return;
        }
        if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            return;
        }
        RectF hud = overlay.getHudGuiRect();
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        RectF hudPx = new RectF(hud.left * scale, hud.top * scale, hud.right * scale, hud.bottom * scale);
        int slack = root.dp(24);
        hudPx.inset(-slack, -slack);

        int screenW = windowWidth();
        int screenH = windowHeight();
        int panelH = panel.getHeight();
        int top = (screenH - panelH) / 2;
        int bottom = top + panelH;

        int width = panelWidth(4);
        if (!intersects(hudPx, margin, top, margin + width, bottom)) {
            applyDock(Gravity.LEFT, margin, width);
            return;
        }
        int rightPos = screenW - margin - width;
        if (!intersects(hudPx, rightPos, top, rightPos + width, bottom)) {
            applyDock(Gravity.RIGHT, margin, width);
            return;
        }
        int slimW = Math.clamp(screenW - 2L * margin, 0, windowWidth() / 6);
        if (slimW < width) {
            if (!intersects(hudPx, margin, top, margin + slimW, bottom)) {
                applyDock(Gravity.LEFT, margin, slimW);
                return;
            }
            int slimRightPos = screenW - margin - slimW;
            if (!intersects(hudPx, slimRightPos, top, slimRightPos + slimW, bottom)) {
                applyDock(Gravity.RIGHT, margin, slimW);
            }
        }
        // cannot satisfy the constraints: ignore and keep the current position
    }

    private void applyDock(int side, int leftMargin, int width) {
        applyDock(side, leftMargin, width, false);
    }

    private void applyDock(int side, int leftMargin, int width, boolean fullHeight) {
        boolean dockRight = side == Gravity.RIGHT;
        int gravity = dockRight ? Gravity.CENTER_VERTICAL | Gravity.RIGHT : Gravity.CENTER_VERTICAL | Gravity.LEFT;
        int rightMargin = dockRight ? margin : 0;
        int height = fullHeight ? MATCH_PARENT : WRAP_CONTENT;
        int verticalMargin = fullHeight ? margin : 0;
        if (panelParams.width == width && panelParams.height == height
                && panelParams.gravity == gravity
                && panelParams.leftMargin == leftMargin && panelParams.rightMargin == rightMargin
                && panelParams.topMargin == verticalMargin
                && panelParams.bottomMargin == verticalMargin) {
            return;
        }
        panelParams.width = width;
        panelParams.height = height;
        panelParams.gravity = gravity;
        panelParams.leftMargin = leftMargin;
        panelParams.rightMargin = rightMargin;
        panelParams.topMargin = verticalMargin;
        panelParams.bottomMargin = verticalMargin;
        panel.requestLayout();
    }

    private int panelWidth(int divisor) {
        int screenW = windowWidth();
        return Math.clamp(screenW - 2L * margin, 0, screenW / divisor);
    }

    /** Both editing rails share one compact width; the config rail keeps the wider default. */
    private int editorPanelWidth() {
        return panelWidth(EDITOR_PANEL_DIVISOR);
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
        public boolean onInterceptTouchEvent(MotionEvent ev) {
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
