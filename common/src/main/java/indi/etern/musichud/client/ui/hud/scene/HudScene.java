package indi.etern.musichud.client.ui.hud.scene;

import com.mojang.blaze3d.platform.Window;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.dto.LyricLine;
import indi.etern.musichud.client.interfaces.IClientEventService;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.hud.layout.Corners;
import indi.etern.musichud.client.ui.hud.layout.TextAlign;
import indi.etern.musichud.client.ui.hud.layout.doc.HudElementKind;
import indi.etern.musichud.client.ui.hud.layout.doc.ColorDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutDocument;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutJsonCodec;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutMigration;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.layout.doc.HudTextMetrics;
import indi.etern.musichud.client.ui.hud.layout.doc.Length;
import indi.etern.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.RadiusDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.SizeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.StyleDoc;
import indi.etern.musichud.client.ui.hud.metadata.ProgressBarData;
import indi.etern.musichud.client.ui.hud.metadata.SceneRenderData;
import indi.etern.musichud.client.ui.hud.presentation.BackgroundState;
import indi.etern.musichud.client.ui.hud.presentation.HudPresentationModel;
import indi.etern.musichud.client.ui.hud.presentation.HudPresenter;
import indi.etern.musichud.client.ui.hud.presentation.HudSignals;
import indi.etern.musichud.client.ui.hud.presentation.ResolvedLayout;
import indi.etern.musichud.client.ui.hud.renderer.*;
import indi.etern.musichud.client.ui.render.gpu.SceneRetirement;
import indi.etern.musichud.client.ui.render.*;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import indi.etern.musichud.client.ui.screen.MusicHudScreen;
import indi.etern.musichud.interfaces.ClientConfig;
import indi.etern.musichud.interfaces.Unregister;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public final class HudScene implements RenderScene, HudTextMetrics {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static volatile HudScene instance;

    private final HudPresenter presenter = HudPresenter.getInstance();
    private final indi.etern.musichud.client.audio.NowPlayingInfo nowPlayingInfo =
            indi.etern.musichud.client.audio.NowPlayingInfo.getInstance();
    private final AlbumImageRenderer IMAGE_RENDERER = new AlbumImageRenderer();
    private final PlayerHeadRenderer PLAYER_HEAD_RENDERER = new PlayerHeadRenderer();
    private final PlayingStatusRenderer PLAYING_STATUS_RENDERER = new PlayingStatusRenderer();
    private final ProgressRenderer PROGRESS_RENDERER = new ProgressRenderer();
    private final Map<String, TextRenderer> textRenderers = new LinkedHashMap<>();
    private final Map<String, String> appliedTexts = new HashMap<>();
    private final ScrollingLyricLineRenderer LYRICS_LINE_RENDERER = new ScrollingLyricLineRenderer();
    private final SceneStyle baseHudStyle = new SceneStyle(0, 0, 0, 0, 0);

    private volatile SceneRenderData hudBaseData;
    private volatile SceneRenderData imageDisplayData;
    private final Map<String, BackgroundSlot> backgroundSlots = new LinkedHashMap<>();
    private volatile ResolvedLayout layout;
    /**
     * Serializes layout mutation (config/editor thread) with measure + draw (render thread).
     * {@link ResolvedLayout} keeps mutable per-node scratch lists, so overlapping arranges corrupt
     * each other.
     */
    private final Object renderLock = new Object();
    private Logger logger;
    private Supplier<String> appliedSkinSupplier;
    private int appliedStatusRevision = -1;
    private Font appliedFont;
    private volatile HudLayoutDocument currentDocument;
    private volatile HudPresetRepository activeRepository;
    /** Set while a screen draws the HUD itself (editor preview).
     * -- SETTER --
     * Set while a screen draws the HUD itself (editor preview).
     */
    @Getter
    @Setter
    private volatile boolean screenOwnedPreview;
    /** True once the hidden HUD has released its cover state. */
    private boolean backgroundPaused;

    @Setter
    private volatile Runnable presetReloadCallback;

    public static void onPresetsReloaded() {
        HudScene scene = instance;
        if (scene == null) return; // Construction will use the published snapshot.
        Runnable callback = scene.presetReloadCallback;
        if (callback != null) callback.run();
        else if (!scene.screenOwnedPreview) scene.refreshStyle();
    }

    private HudScene() {
        presenter.setLyricSink(new HudPresenter.LyricSink() {
            @Override
            public void submit(ScrollingLyricLineRenderer.Line line1, ScrollingLyricLineRenderer.Line line2) {
                LYRICS_LINE_RENDERER.setLines(line1, line2, true);
                invalidateLayoutMeasurements();
            }

            @Override
            public void clear() {
                LYRICS_LINE_RENDERER.clear();
                invalidateLayoutMeasurements();
            }
        });
        applyConfigPlacement();
        refreshStyle();
        registerPipelinePrecompile();
    }

    /**
     * The background chain's GLSL compiles on first use (~200 ms with a cold driver cache), so
     * compiling it lazily stalls the moment the first song starts. The first client tick happens
     * during startup, long before any background is rendered; the hook retries until the render
     * device is ready and then unregisters itself.
     */
    private void registerPipelinePrecompile() {
        try {
            Unregister[] handle = new Unregister[1];
            handle[0] = IClientEventService.getInstance().registerClientTickPost(() -> {
                RenderRuntime runtime = RenderRuntime.getInstance();
                runtime.precompileScenePipelines();
                if (runtime.isPipelinePrecompileSettled() && handle[0] != null) {
                    handle[0].unregister();
                }
            });
        } catch (RuntimeException failure) {
            logger().debug("While registering the scene pipeline precompile hook", failure);
        }
    }

    public static HudScene getInstance() {
        if (instance == null) {
            synchronized (HudScene.class) {
                if (instance == null) {
                    instance = new HudScene();
                }
            }
        }
        return instance;
    }

    public void render(SceneRenderContext context) {
        if (screenOwnedPreview) {
            return;
        }
        synchronized (renderLock) {
            try {
                // State advances even while hidden.
                updateFrameState();
                if (MusicHudScreen.isHudOccluded()
                        || presenter.getModel().getHudAlpha() <= 1e-4f) {
                    if (!backgroundPaused) {
                        backgroundPaused = true;
                        // Release the artwork and cover targets the paused background no longer shows.
                        for (BackgroundSlot slot : backgroundSlots.values()) {
                            slot.renderer.releaseCoverState();
                        }
                    }
                    return;
                }
                backgroundPaused = false;
                drawFrame(context);
            } catch (Exception e) {
                logger().error("While rendering HUD frame", e);
            }
        }
    }

    /** Draws the HUD from a screen-owned pass; the HUD layer stays silent meanwhile. */
    public void renderOwned(SceneRenderContext context) {
        synchronized (renderLock) {
            try {
                updateFrameState();
                backgroundPaused = false;
                if (presenter.getModel().getHudAlpha() <= 1e-4f) {
                    return;
                }
                logPreviewFrame(context);
                drawFrame(context);
            } catch (Exception e) {
                logger().error("While rendering HUD preview frame", e);
            }
        }
    }

    private long lastPreviewLogMillis;

    private void logPreviewFrame(SceneRenderContext context) {
        long now = System.currentTimeMillis();
        if (now - lastPreviewLogMillis < 2000) {
            return;
        }
        lastPreviewLogMillis = now;
/*
        logger().info("HUD preview frame: gui={}x{} base=({}, {}) {}x{} alpha={}",
                context.guiWidth(), context.guiHeight(), baseHudStyle.getX(), baseHudStyle.getY(),
                baseHudStyle.getWidth(), baseHudStyle.getHeight(),
                presenter.getModel().getHudAlpha());
*/
    }

    /** Applies preview zoom and placement in one layout mutation, so a frame cannot see half of it. */
    public void setPreviewView(float multiplier, float leftGui, float topGui) {
        if (!Float.isFinite(multiplier) || !Float.isFinite(leftGui) || !Float.isFinite(topGui)) {
            return;
        }
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null) {
                return;
            }
            current.setScaleMultiplier(multiplier);
            // Preview zoom rescales the whole layout; the size springs would lag a frame behind.
            current.snapAnimations();
            current.setExplicitPlacement(leftGui, topGui);
            configureRenderers(current);
        }
    }

    /** Editor preview zoom; re-resolves the layout and the renderer font sizes. */
    public void setPreviewScale(float multiplier) {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null || !Float.isFinite(multiplier)) {
                return;
            }
            current.setScaleMultiplier(multiplier);
            // Preview zoom rescales the whole layout; the size springs would lag a frame behind.
            current.snapAnimations();
            configureRenderers(current);
        }
    }

    public void setPreviewPlacement(float leftGui, float topGui) {
        if (!Float.isFinite(leftGui) || !Float.isFinite(topGui)) {
            return;
        }
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current != null) {
                current.setExplicitPlacement(leftGui, topGui);
            }
        }
    }

    public void clearPreviewPlacement() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current != null) {
                current.clearExplicitPlacement();
            }
        }
    }

    /** Applies an edited document to the live scene without touching the preview placement. */
    public void applyDocument(HudPresetRepository repository, HudLayoutDocument document) {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null || document == null) {
                return;
            }
            boolean scaleChanged = currentDocument == null
                    || Math.abs(currentDocument.scale() - document.scale()) > 1e-5f;
            activeRepository = repository;
            currentDocument = document;
            current.apply(document);
            // Whole-layout scale changes must stay rigid, matching the editor preview zoom.
            if (scaleChanged) current.snapAnimations();
            current.arrange(signals(presenter.getModel()), guiWidth(), guiHeight(),
                    System.nanoTime());
            configureRenderers(current);
        }
    }

    public HudLayoutDocument currentDocument() {
        return currentDocument;
    }

    /** Node geometry for the editor canvas, in GUI units with root-local offsets. */
    public record EditorNode(String id, int depth, boolean box,
                             float left, float top, float width, float height,
                             boolean visible) {
    }

    public record EditorSnapshot(icyllis.modernui.graphics.RectF hudRect,
                                 List<EditorNode> nodes, HudLayoutDocument document) {
    }

    public record DesignSize(float width, float height) {
    }

    public EditorSnapshot editorSnapshot() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            HudLayoutDocument document = currentDocument;
            if (current == null || document == null || current.tree() == null) {
                return null;
            }
            if (current.tree().isDirty()) {
                // Node rects are only valid after a pass; a fresh rebuild starts at zero.
                current.arrange(signals(presenter.getModel()), guiWidth(), guiHeight(),
                        System.nanoTime());
            }
            List<EditorNode> nodes = new java.util.ArrayList<>();
            collectEditorNodes(document.root(), 0, current.tree(), nodes, true);
            return new EditorSnapshot(hudGuiRect(), nodes, document);
        }
    }

    /** Full design size with every visibleWhen forced true; used by the editor's fit. */
    public DesignSize editorDesignSize() {
        synchronized (renderLock) {
            HudLayoutDocument document = currentDocument;
            if (document == null) {
                return new DesignSize(0f, 0f);
            }
            try {
                ResolvedLayout design = new ResolvedLayout(new SceneStyle(0, 0, 0, 0, 0), this,
                        this::resolveText);
                design.apply(document);
                design.arrange(HudSignals.ALL, guiWidth(), guiHeight(), System.nanoTime(), true);
                return new DesignSize(design.contentWidth(), design.contentHeight());
            } catch (RuntimeException failure) {
                logger().debug("While measuring the editor design size", failure);
                return new DesignSize(0f, 0f);
            }
        }
    }

    private static void collectEditorNodes(NodeDoc node, int depth,
                                           indi.etern.musichud.client.ui.hud.layout.LayoutTree tree,
                                           List<EditorNode> out, boolean ancestorVisible) {
        indi.etern.musichud.client.ui.hud.layout.LayoutNode layoutNode = tree.node(node.id());
        boolean visible = ancestorVisible && (layoutNode == null || layoutNode.isLayoutVisible());
        if (layoutNode != null) {
            out.add(new EditorNode(node.id(), depth, node instanceof NodeDoc.BoxDoc,
                    layoutNode.getX(), layoutNode.getY(),
                    layoutNode.getWidth(), layoutNode.getHeight(), visible));
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                collectEditorNodes(child, depth + 1, tree, out, visible);
            }
        }
    }

    private void updateFrameState() {
        presenter.updateFrame();
        HudPresentationModel model = presenter.getModel();

        float alpha = model.getHudAlpha();
        baseHudStyle.setAlpha(alpha);

        ResolvedLayout current = layout;
        if (current != null && !screenOwnedPreview) {
            float previousScale = current.scaleMultiplier();
            current.setScaleMultiplier(0.9f + 0.1f * alpha);
            if (current.scaleMultiplier() != previousScale) {
                current.snapAnimations();
                configureRenderers(current);
            }
        }
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        Font font = minecraft == null ? null : minecraft.font;
        //noinspection ConstantValue
        if (font != null && font != appliedFont) {
            // Startup measures text before Minecraft.font exists; re-measure once it is ready.
            appliedFont = font;
            if (current != null) {
                current.invalidateMeasurements();
            }
        }
        if (applyTexts(current, model)) {
            current.invalidateMeasurements();
        }

        Supplier<String> skinSupplier = model.getPlayerSkinSupplier();
        if (skinSupplier != appliedSkinSupplier) {
            PLAYER_HEAD_RENDERER.setPlayerSkinSupplier(skinSupplier);
            appliedSkinSupplier = skinSupplier;
        }
        if (appliedStatusRevision != model.getStatusRevision()) {
            PLAYING_STATUS_RENDERER.updateStatus(model.getAudioStatus());
            appliedStatusRevision = model.getStatusRevision();
        }

        for (TextRenderer renderer : textRenderers.values()) {
            renderer.update();
        }
        PLAYER_HEAD_RENDERER.update();
        LYRICS_LINE_RENDERER.update();

        if (current != null) {
            current.arrange(signals(model), guiWidth(), guiHeight(), System.nanoTime());
        }
        updateArtworkSourceSize();
    }

    /** Composes every text component and updates its renderer; returns whether any string changed. */
    private boolean applyTexts(ResolvedLayout current, HudPresentationModel model) {
        if (current == null) {
            return false;
        }
        boolean changed = false;
        Set<String> live = new HashSet<>();
        for (ResolvedLayout.TextSpec spec : current.textSpecs()) {
            live.add(spec.id());
            TextRenderer renderer = textRenderers.get(spec.id());
            if (renderer == null) {
                continue;
            }
            String text = composeText(spec.template(), model);
            renderer.setText(text);
            if (!text.equals(appliedTexts.put(spec.id(), text))) {
                changed = true;
            }
        }
        if (appliedTexts.keySet().retainAll(live)) {
            changed = true;
        }
        return changed;
    }

    /** Template resolver used by the layout measurement pass. */
    private String resolveText(String template) {
        return composeText(template, presenter.getModel());
    }

    private static String composeText(String template, HudPresentationModel model) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template
                .replace("{name}", nullToEmpty(model.getTitle()))
                .replace("{artists}", nullToEmpty(model.getArtists()))
                .replace("{album}", nullToEmpty(model.getAlbum()))
                .replace("{play_time}", nullToEmpty(model.getPlayTime()))
                .replace("{total_time}", nullToEmpty(model.getTotalTime()))
                .replace("{remaining_time}", nullToEmpty(model.getRemainingTime()));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private HudSignals signals(HudPresentationModel model) {
        return new HudSignals(
                hasText(model.getTitle()),
                hasText(model.getArtists()),
                hasText(model.getAlbum()),
                LyricLine.hasTimedBodyLines(nowPlayingInfo.getLyricLines()),
                PLAYER_HEAD_RENDERER.isVisible(),
                PLAYING_STATUS_RENDERER.isVisible(),
                !model.isIdle());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static float guiWidth() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledWidth();
    }

    private static float guiHeight() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.getWindow() == null) {
            return 0;
        }
        return minecraft.getWindow().getGuiScaledHeight();
    }

    /** Feeds the album-art display size. */
    private void updateArtworkSourceSize() {
        SceneRenderData data = imageDisplayData;
        if (data == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null) {
            return;
        }
        Window window = minecraft.getWindow();
        //noinspection ConstantValue
        if (window == null) {
            return;
        }
        SceneStyle style = data.getHudStyle();
        if (style == null) {
            return;
        }
        int longEdge = (int) Math.ceil(Math.max(style.getWidth(), style.getHeight())
                * window.getGuiScale());
        presenter.setSourceSize(longEdge);
    }

    private void drawFrame(SceneRenderContext context) {
        ResolvedLayout current = layout;
        if (current == null) {
            // refreshStyle() failed before configuring any renderer (e.g. very early startup).
            return;
        }
        for (BackgroundSlot slot : backgroundSlots.values()) {
            slot.renderer.render(context);
        }
        IMAGE_RENDERER.render(context);
        PLAYER_HEAD_RENDERER.render(context);
        PLAYING_STATUS_RENDERER.render(context);
        PROGRESS_RENDERER.render(context);
        for (ResolvedLayout.TextSpec spec : current.textSpecs()) {
            TextRenderer renderer = textRenderers.get(spec.id());
            if (renderer != null) {
                renderer.render(context);
            }
        }
        LYRICS_LINE_RENDERER.render(context);
    }

    /** Re-reads the anchor and offsets; the layout file owns size, radius and scale. */
    public void updateLayoutFromConfig() {
        synchronized (renderLock) {
            applyConfigPlacement();
        }
    }

    private void applyConfigPlacement() {
        ResolvedLayout current = layout;
        if (current == null) {
            return;
        }
        current.setPlacement(
                HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()));
        current.setOffset(clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY());
    }

    /** Current HUD rect in GUI space, or {@code null} before the first layout. */
    public icyllis.modernui.graphics.RectF hudGuiRect() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            if (current == null) {
                return null;
            }
            SceneStyle base = current.baseStyle();
            float width = base.getWidth();
            float height = base.getHeight();
            if (width <= 0 || height <= 0) {
                return null;
            }
            if (current.hasExplicitPlacement()) {
                float left = current.explicitLeft();
                float top = current.explicitTop();
                return new icyllis.modernui.graphics.RectF(left, top, left + width, top + height);
            }
            float guiWidth = guiWidth();
            float guiHeight = guiHeight();
            if (guiWidth <= 0 || guiHeight <= 0) {
                return null;
            }
            return indi.etern.musichud.client.utils.ui.HudRootPlacement.computeGuiRect(
                    (int) guiWidth, (int) guiHeight,
                    HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                    VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()),
                    clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY(),
                    Math.round(width), Math.round(height));
        }
    }

    /** Root width in design units; the measured width is used when the root is not fixed. */
    public float rootWidthDu() {
        synchronized (renderLock) {
            HudLayoutDocument document = currentDocument;
            if (document == null) {
                return 0f;
            }
            SizeDoc width = document.root().style().width();
            Length value = width.value();
            if (width.isFixed() && value != null) {
                return value.toPx(1f);
            }
            ResolvedLayout current = layout;
            float scale = document.scale();
            return current == null || scale <= 0 ? 0f : current.contentWidth() / scale;
        }
    }

    /** Writes the root width in design units; the config screen is only a view over the document. */
    public void setRootWidthDu(float widthDu) {
        updateRootStyle("width", SizeDoc.fixed(Length.du(Math.clamp(widthDu, 4f, 4096f))));
    }

    /** Root corner radius in design units, or 0 when the document uses auto/percent. */
    public float rootRadiusDu() {
        HudLayoutDocument document = currentDocument;
        if (document == null) {
            return 0f;
        }
        return document.root().style().radius() instanceof RadiusDoc.Fixed(Corners corners)
                ? corners.topLeft() : 0f;
    }

    /** Root corners in GUI units, per corner, including the document scale. */
    public Corners rootCorners() {
        synchronized (renderLock) {
            ResolvedLayout current = layout;
            return current == null ? Corners.NONE : current.baseStyle().getCorners();
        }
    }

    public void setRootRadiusDu(float radiusDu) {
        updateRootStyle("radius", new RadiusDoc.Fixed(
                Corners.all(Math.clamp(radiusDu, 0f, 4096f))));
    }

    private void updateRootStyle(String key, Object value) {
        HudLayoutDocument document = currentDocument != null ? currentDocument : loadDocument(new HudPresetRepository());
        if (document == null) {
            return;
        }
        NodeDoc.BoxDoc root = document.root();
        java.util.Map<String, Object> values = new java.util.LinkedHashMap<>(root.style().values());
        values.put(key, value);
        HudLayoutDocument updated = document.withRoot(new NodeDoc.BoxDoc(
                root.id(), root.direction(), StyleDoc.of(values), root.children()));
        if (updated.equals(document)) {
            return;
        }
        persistAndApply(updated);
    }

    /**
     * Applies a document in memory and persists it. The config panel edits the document on every
     * slider step, so re-reading and re-parsing the file here would stall the drag.
     */
    private void persistAndApply(HudLayoutDocument updated) {
        HudPresetRepository repository = activeRepository;
        if (repository == null || !repository.save(clientConfig.getActiveLayout(), updated)) return;
        if (layout == null) {
            refreshStyle();
            return;
        }
        applyDocument(repository, updated);
    }

    /** Scale of the active layout document. */
    public float layoutScale() {
        HudLayoutDocument document = currentDocument;
        return document == null ? 1f : document.scale();
    }

    /** Sets the active layout scale absolutely; used by the panel resize handles. */
    public void setLayoutScale(float scale) {
        HudLayoutDocument document = currentDocument != null ? currentDocument : loadDocument(new HudPresetRepository());
        if (document == null) {
            return;
        }
        float target = Math.clamp(scale, 0.25f, 8f);
        if (Math.abs(target - document.scale()) < 1e-4f) {
            return;
        }
        // Legacy mirror only; the document scale is the source of truth.
        clientConfig.setHudHeight(Math.clamp(Math.round(target * 40f), 16, 256));
        clientConfig.save();
        persistAndApply(document.withScale(target));
    }

    /** Multiplies the active layout scale. */
    public void scaleLayout(float factor) {
        setLayoutScale(layoutScale() * factor);
    }

    public void refreshStyle() {
        refreshStyle(new HudPresetRepository());
    }

    public void refreshStyle(HudPresetRepository repository) {
        HudLayoutDocument document;
        try {
            document = loadDocument(repository);
        } catch (Exception e) {
            logger().error("While loading HUD style", e);
            return;
        }
        if (document == null) {
            return;
        }
        synchronized (renderLock) {
            try {
                ResolvedLayout next = new ResolvedLayout(baseHudStyle, this, this::resolveText);
                next.setPlacement(
                        HorizontalAlign.valueOf(clientConfig.getHudHorizontalPosition()),
                        VerticalAlign.valueOf(clientConfig.getHudVerticalPosition()));
                next.setOffset(clientConfig.getHudOffsetX(), clientConfig.getHudOffsetY());
                next.apply(document);
                next.arrange(signals(presenter.getModel()), guiWidth(), guiHeight(),
                        System.nanoTime());
                configureRenderers(next);
                activeRepository = repository;
                currentDocument = document;
                // Swap after the first arrange: a live swap lets the render thread measure the same tree.
                layout = next;
            } catch (Exception e) {
                logger().error("While refresh HUD style", e);
            }
        }
    }

    private HudLayoutDocument loadDocument(HudPresetRepository repository) {
        if (repository.ready() && !clientConfig.isHudLayoutMigrated()) migrateIfNeeded(repository);
        String id = clientConfig.getActiveLayout();
        HudLayoutJsonCodec.LoadResult result = repository.load(id);
        logIssues(id, result.issues());
        return result.document();
    }

    private void migrateIfNeeded(HudPresetRepository repository) {
        // Do not create a shadow that would mask future resource packs on a fresh install.
        if (clientConfig.getHudWidth() != clientConfig.getDefaultHudWidth()
                || clientConfig.getHudHeight() != clientConfig.getDefaultHudHeight()
                || clientConfig.getHudCornerRadius() != clientConfig.getDefaultHudCornerRadius()) {
            var root = repository.resolve(HudPresetRepository.DEFAULT_ID);
            HudLayoutDocument migrated = HudLayoutMigration.migrate(clientConfig, root.document());
            if (!repository.save(HudPresetRepository.DEFAULT_ID, migrated)) {
                logger().warn("Could not persist the migrated HUD layout");
                return;
            }
        }
        clientConfig.setHudLayoutMigrated(true);
        clientConfig.save();
    }

    private void logIssues(String id, List<indi.etern.musichud.client.ui.hud.layout.doc.LayoutIssue> issues) {
        for (var issue : issues) {
            if (issue.isError()) {
                logger().warn("HUD layout '{}' {}", id, issue);
            } else {
                logger().info("HUD layout '{}' {}", id, issue);
            }
        }
    }

    @Override
    public float displayWidth(String text, float fontSizePx) {
        return TextRenderer.measureTextWidth(text, fontSizePx);
    }

    @Override
    public float lyricsHeight(float line1Px, float line2Px, float lineSpacingPx) {
        return LYRICS_LINE_RENDERER.measureDisplayHeight(line1Px, line2Px, lineSpacingPx);
    }

    private void invalidateLayoutMeasurements() {
        ResolvedLayout current = layout;
        if (current != null) {
            current.invalidateMeasurements();
        }
    }

    private void configureRenderers(ResolvedLayout current) {
        configureBackgrounds(current);
        configureImageRenderer(current.style(HudElementKind.COVER));
        configureProgressRenderer(current.style(HudElementKind.PROGRESS));

        PLAYING_STATUS_RENDERER.configure(current.style(HudElementKind.STATUS));
        PLAYING_STATUS_RENDERER.setVisibility(true);
        PLAYER_HEAD_RENDERER.configure(current.style(HudElementKind.HEAD));
        configureTextRenderers(current);

        LYRICS_LINE_RENDERER.setHudStyle(current.style(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLine1Height(current.fontSize(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLine2Height(current.subFontSize(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setLineSpacing(current.lineSpacing(HudElementKind.LYRICS));
        LYRICS_LINE_RENDERER.setUnsungColor(colorOr(current.lyricsColor(), Theme.HUD_FADE_COLOR));
        LYRICS_LINE_RENDERER.setHighlightColor(
                colorOr(current.lyricsHighlightColor(), Theme.HUD_EMPHASIZE_COLOR));
        LYRICS_LINE_RENDERER.setTranslationColor(
                colorOr(current.lyricsTranslationColor(), Theme.HUD_FADE_COLOR));
    }

    /** Reuses one renderer per text component; document order is kept by the specs list. */
    private void configureTextRenderers(ResolvedLayout current) {
        Set<String> live = new HashSet<>();
        for (ResolvedLayout.TextSpec spec : current.textSpecs()) {
            live.add(spec.id());
            TextRenderer renderer = textRenderers.computeIfAbsent(spec.id(), id -> new TextRenderer());
            renderer.configure(spec.style(), colorOr(spec.color(), Theme.NORMAL_TEXT_COLOR),
                    textPosition(spec.align()), spec.fontSize(), spec.marquee());
        }
        textRenderers.keySet().retainAll(live);
        appliedTexts.keySet().retainAll(live);
    }

    private static int colorOr(ColorDoc color, int fallback) {
        return color == null ? fallback : color.value();
    }

    private static TextRenderer.Position textPosition(TextAlign align) {
        return switch (align) {
            case LEFT -> TextRenderer.Position.LEFT;
            case CENTER -> TextRenderer.Position.CENTER;
            case RIGHT -> TextRenderer.Position.RIGHT;
        };
    }

    private void configureProgressRenderer(SceneStyle hudStyle) {
        PROGRESS_RENDERER.setProgressData(new ProgressBarData(
                hudStyle,
                Theme.HUD_PROGRESS_LEFT,
                Theme.HUD_PROGRESS_CURRENT,
                Theme.HUD_PROGRESS_BACKGROUND,
                6f,
                2f,
                0.01f
        ));
    }

    private void configureBackgrounds(ResolvedLayout current) {
        List<ResolvedLayout.BackgroundRef> refs = current.backgroundRefs();
        Set<String> live = new HashSet<>();
        for (ResolvedLayout.BackgroundRef ref : refs) {
            live.add(ref.id());
            BackgroundSlot slot = backgroundSlots.get(ref.id());
            if (slot == null) {
                slot = new BackgroundSlot();
                backgroundSlots.put(ref.id(), slot);
            }
            if (slot.data == null) {
                slot.data = new SceneRenderData(ref.style());
                slot.data.setTransitionableBackground(BackgroundState.getInstance().getTransition());
            } else {
                slot.data.setHudStyle(ref.style());
            }
            slot.renderer.configure(slot.data, ref.doc(), baseHudStyle);
        }
        List<BackgroundSlot> stale = new ArrayList<>();
        backgroundSlots.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) {
                return false;
            }
            stale.add(entry.getValue());
            return true;
        });
        // The editor runs on the ModernUI thread, which has no GL context: releases are retired to
        // a rendered frame (and never run while a recording could still sample them).
        for (BackgroundSlot slot : stale) {
            SceneRetirement.retire(slot.renderer::release);
        }
        hudBaseData = backgroundSlots.isEmpty() ? null
                : backgroundSlots.values().iterator().next().data;
    }

    private static final class BackgroundSlot {
        private final BackgroundRenderer renderer = new BackgroundRenderer(BackgroundTarget.HUD);
        private SceneRenderData data;
    }

    private void configureImageRenderer(SceneStyle imageHudStyle) {
        if (imageDisplayData == null) {
            imageDisplayData = new SceneRenderData(imageHudStyle);
            imageDisplayData.setTransitionableBackground(BackgroundState.getInstance().getTransition());
        } else {
            imageDisplayData.setHudStyle(imageHudStyle);
        }
        imageDisplayData.setFallback(hudBaseData);
        IMAGE_RENDERER.configure(imageDisplayData);
    }

    private Logger logger() {
        if (logger == null) {
            logger = MusicHud.getLogger(HudScene.class);
        }
        return logger;
    }
}
