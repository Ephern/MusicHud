package indi.etern.musichud.client.ui.hud.presentation;

import indi.etern.musichud.client.ui.hud.layout.*;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.ui.render.HorizontalAlign;
import indi.etern.musichud.client.ui.render.SceneStyle;
import indi.etern.musichud.client.ui.render.VerticalAlign;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Resolved form of a {@link HudLayoutDocument}: stable {@link SceneStyle} objects plus the compiled
 * layout tree. Re-applying a document reuses the styles, so renderers never need re-configuring
 * unless the set of elements changes.
 */
public final class ResolvedLayout {
    private static final float DEFAULT_SUB_LYRICS_FONT = 5f;
    private static final float DEFAULT_LINE_SPACING = 2f;

    private final SceneStyle base;
    private final SceneStyle rootBackgroundStyle = new SceneStyle(0, 0, 0, 0, 0);
    private final HudTextMetrics metrics;
    private final UnaryOperator<String> textResolver;
    private final Map<String, SceneStyle> leafStyles = new HashMap<>();
    private final Map<String, SceneStyle> boxStyles = new HashMap<>();
    private final Map<String, RadiusDoc> radiusById = new HashMap<>();
    private final Map<String, Corners> autoRadii = new HashMap<>();
    private final Map<String, Corners> fixedRadii = new HashMap<>();
    private final Map<String, Float> fontSizes = new HashMap<>();
    private final Map<String, Float> subFontSizes = new HashMap<>();
    private final Map<String, Float> lineSpacings = new HashMap<>();
    private final Map<String, ElementAnimator> animatorById = new HashMap<>();
    private final List<AnimEntry> animations = new ArrayList<>();
    private final List<BackgroundRef> backgrounds = new ArrayList<>();
    private final List<TextSpec> textSpecs = new ArrayList<>();
    private final Map<String, Float> animatedAlpha = new HashMap<>();
    private @Nullable ColorDoc lyricsColor;
    private @Nullable ColorDoc lyricsHighlightColor;
    private @Nullable ColorDoc lyricsTranslationColor;
    private boolean snapAnimations;

    private HudLayoutDocument document;
    private LayoutTree tree;
    private float scaleMultiplier = 1f;
    private boolean rootHasFixedWidth;
    private float rootWidth;
    private HorizontalAlign horizontalAlign = HorizontalAlign.LEFT;
    private VerticalAlign verticalAlign = VerticalAlign.TOP;
    private float offsetX;
    private float offsetY;
    private boolean explicitPlacement;
    private float explicitLeft;
    private float explicitTop;

    private record PendingAnim(String id, HudCondition condition, boolean horizontal,
                               List<String> leafIds, boolean baseVisible, boolean followNatural) {
    }

    private record PendingBackground(String id, BackgroundDoc doc) {
    }

    private record AnimEntry(HudCondition condition, LayoutNode node, boolean horizontal,
                             List<SceneStyle> styles, ElementAnimator animator, boolean baseVisible,
                             boolean followNatural) {
    }

    /** One text component: id, template and resolved rendering settings. */
    public record TextSpec(String id, String template, SceneStyle style, float fontSize,
                           TextAlign align, @Nullable ColorDoc color, boolean marquee) {
    }

    public ResolvedLayout(SceneStyle base, HudTextMetrics metrics,
                          UnaryOperator<String> textResolver) {
        this.base = base;
        this.metrics = metrics;
        this.textResolver = textResolver == null ? template -> "" : textResolver;
        rootBackgroundStyle.setParent(base);
        for (HudElementKind kind : HudElementKind.values()) {
            SceneStyle style = new SceneStyle(0, 0, 0, 0, 0);
            style.setParent(base);
            leafStyles.put(kind.id(), style);
        }
    }

    public void apply(HudLayoutDocument document) {
        this.document = document;
        rebuild();
    }

    public HudLayoutDocument document() {
        return document;
    }

    public SceneStyle baseStyle() {
        return base;
    }

    public LayoutTree tree() {
        return tree;
    }

    public SceneStyle style(HudElementKind kind) {
        return leafStyles.get(kind.id());
    }

    public List<TextSpec> textSpecs() {
        return textSpecs;
    }

    public @Nullable ColorDoc lyricsColor() {
        return lyricsColor;
    }

    public @Nullable ColorDoc lyricsHighlightColor() {
        return lyricsHighlightColor;
    }

    public @Nullable ColorDoc lyricsTranslationColor() {
        return lyricsTranslationColor;
    }

    public SceneStyle boxStyle(String id) {
        return boxStyles.get(id);
    }

    /** One box that draws a backdrop; {@code style} is already parented to the root. */
    public record BackgroundRef(String id, SceneStyle style, BackgroundDoc doc) {
    }

    public List<BackgroundRef> backgroundRefs() {
        return backgrounds;
    }

    public SceneStyle primaryBackgroundStyle() {
        return backgrounds.isEmpty() ? base : backgrounds.getFirst().style();
    }

    public float fontSize(HudElementKind kind) {
        return fontSizes.getOrDefault(kind.id(), 0f);
    }

    public float subFontSize(HudElementKind kind) {
        return subFontSizes.getOrDefault(kind.id(), 0f);
    }

    public float lineSpacing(HudElementKind kind) {
        return lineSpacings.getOrDefault(kind.id(), 0f);
    }

    public void setPlacement(HorizontalAlign horizontal, VerticalAlign vertical) {        this.horizontalAlign = horizontal;
        this.verticalAlign = vertical;
    }

    public void setOffset(float x, float y) {
        this.offsetX = x;
        this.offsetY = y;
    }

    /** Preview zoom applied on top of the document scale, used by the editor. */
    public void setScaleMultiplier(float multiplier) {
        if (!Float.isFinite(multiplier)) {
            return;
        }
        float clamped = Math.clamp(multiplier, 0.1f, 8f);
        if (Math.abs(clamped - scaleMultiplier) < 1e-4f) {
            return;
        }
        scaleMultiplier = clamped;
        if (document != null) {
            rebuild();
        }
    }

    public float scaleMultiplier() {
        return scaleMultiplier;
    }

    /** Editor preview: place the HUD at an explicit position instead of the configured anchor. */
    public void setExplicitPlacement(float left, float top) {
        this.explicitPlacement = true;
        this.explicitLeft = left;
        this.explicitTop = top;
    }

    public void clearExplicitPlacement() {
        this.explicitPlacement = false;
    }

    public boolean hasExplicitPlacement() {
        return explicitPlacement;
    }

    public float explicitLeft() {
        return explicitLeft;
    }

    public float explicitTop() {
        return explicitTop;
    }

    public float contentWidth() {
        return tree == null ? 0 : tree.root().getWidth();
    }

    public float contentHeight() {
        return tree == null ? 0 : tree.root().getHeight();
    }

    /** Forces the next arrange to re-measure, e.g. after the displayed text changed. */
    public void invalidateMeasurements() {
        if (tree != null) {
            tree.invalidate();
        }
    }

    /**
     * Makes the next arrange snap every size spring to its measured size. Preview zoom scales the
     * whole layout at once, so the 200 ms follower would otherwise make the HUD lag behind.
     */
    public void snapAnimations() {
        snapAnimations = true;
    }

    public void arrange(HudSignals signals, float availableWidth, float availableHeight, long nowNanos) {
        arrange(signals, availableWidth, availableHeight, nowNanos, false);
    }

    /** {@code forceVisible} is used for editor design sizing: every visibleWhen is treated as true. */
    public void arrange(HudSignals signals, float availableWidth, float availableHeight, long nowNanos,
                        boolean forceVisible) {
        if (tree == null) {
            return;
        }
        float width = rootHasFixedWidth ? rootWidth : availableWidth;
        // Pass 1 resolves the natural sizes with no overrides, so the springs can chase the content.
        for (AnimEntry entry : animations) {
            entry.node.clearSizeOverrides();
        }
        tree.invalidate();
        tree.measureAndArrange(width, availableHeight);
        updateAnimators(signals, nowNanos, forceVisible);
        tree.invalidate();
        // Pass 2 arranges with the animated sizes.
        tree.measureAndArrange(width, availableHeight);
        publishPlacement(tree.root().getWidth(), tree.root().getHeight());
        postArrange();
    }

    private void updateAnimators(HudSignals signals, long nowNanos, boolean forceVisible) {
        animatedAlpha.clear();
        Set<SceneStyle> animated = new HashSet<>();
        for (AnimEntry entry : animations) {
            boolean targetVisible = entry.baseVisible
                    && (forceVisible || entry.condition.test(signals::value));
            entry.animator.setTarget(targetVisible, nowNanos);
            float natural = entry.horizontal ? entry.node.getWidth() : entry.node.getHeight();
            entry.animator.setNatural(natural, nowNanos, entry.followNatural);
            if (snapAnimations) {
                entry.animator.snapSize();
            }
            entry.animator.advance(nowNanos);
            animatedAlpha.put(entry.node.getId(), entry.animator.alpha());
            // Content-sized axes follow the spring; parent-driven axes only get an override while
            // a visibility transition needs them (otherwise they would fight the parent).
            if (entry.followNatural || entry.animator.phase() != ElementAnimator.Phase.SHOWN) {
                float size = entry.animator.size();
                if (entry.horizontal) {
                    entry.node.setSizeOverrides(size, Float.NaN);
                } else {
                    entry.node.setSizeOverrides(Float.NaN, size);
                }
            } else {
                entry.node.clearSizeOverrides();
            }
            entry.node.setVisible(!entry.animator.hidden());
            entry.node.setFlowProgress(entry.animator.flowProgress());
            float alpha = entry.animator.alpha();
            for (SceneStyle style : entry.styles) {
                style.setAlpha(alpha);
                animated.add(style);
            }
        }
        snapAnimations = false;
        for (Map.Entry<String, SceneStyle> entry : leafStyles.entrySet()) {
            if (!animated.contains(entry.getValue())) {
                entry.getValue().setAlpha(1f);
            }
        }
    }

    private void publishPlacement(float width, float height) {
        if (explicitPlacement) {
            base.setHorizontalAlign(HorizontalAlign.LEFT);
            base.setVerticalAlign(VerticalAlign.TOP);
            base.setBounds(explicitLeft, explicitTop, width, height);
        } else {
            base.setHorizontalAlign(horizontalAlign);
            base.setVerticalAlign(verticalAlign);
            base.setBounds(offsetX, offsetY, width, height);
        }
    }

    private void postArrange() {
        Set<String> visible = new HashSet<>();
        applyLayoutState(tree.root(), true, false, 0f, 0f, 0f, 0f, visible);
        for (Map.Entry<String, SceneStyle> entry : leafStyles.entrySet()) {
            if (!visible.contains(entry.getKey())) {
                entry.getValue().setBounds(0, 0, 0, 0);
                continue;
            }
            applyRadius(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, SceneStyle> entry : boxStyles.entrySet()) {
            if (entry.getValue() == base) {
                continue;
            }
            if (!visible.contains(entry.getKey())) {
                entry.getValue().setBounds(0, 0, 0, 0);
                continue;
            }
            applyRadius(entry.getKey(), entry.getValue());
        }
        if (document != null) {
            applyRadius(document.root().id(), base);
        }
        applyBackgroundAlpha();
    }

    /**
     * One pass over the layout tree for clipping and effective visibility: a node inherits its
     * ancestors' clip and visibility, so hiding a box also hides (and zeroes) its whole subtree.
     */
    private void applyLayoutState(LayoutNode node, boolean inheritedVisible, boolean hasClip,
                                  float left, float top, float right, float bottom,
                                  Set<String> visible) {
        boolean nodeVisible = inheritedVisible && node.isLayoutVisible();
        String id = node.getId();
        if (nodeVisible) {
            visible.add(id);
        }
        SceneStyle style = leafStyles.get(id);
        if (style == null) {
            style = boxStyles.get(id);
        }
        if (style != null) {
            if (hasClip) {
                style.setClip(left, top, right, bottom);
            } else {
                style.clearClip();
            }
        }
        float nodeLeft = node.getX();
        float nodeTop = node.getY();
        float nodeRight = nodeLeft + node.getWidth();
        float nodeBottom = nodeTop + node.getHeight();
        if (hasClip) {
            nodeLeft = Math.max(nodeLeft, left);
            nodeTop = Math.max(nodeTop, top);
            nodeRight = Math.min(nodeRight, right);
            nodeBottom = Math.min(nodeBottom, bottom);
        }
        if (node instanceof FlexBox box) {
            // Root padding is a design inset, not a viewport: negative values deliberately let the
            // content overhang the root box, so clipping the direct children would cut it.
            boolean clipChildren = !(node == tree.root() && node.hasPadding());
            for (LayoutNode child : box.children()) {
                applyLayoutState(child, nodeVisible, clipChildren, nodeLeft, nodeTop, nodeRight,
                        nodeBottom, visible);
            }
        }
    }

    private void applyBackgroundAlpha() {
        for (Map.Entry<String, SceneStyle> entry : boxStyles.entrySet()) {
            if (entry.getValue() != base) {
                entry.getValue().setAlpha(1f);
            }
        }
        for (BackgroundRef ref : backgrounds) {
            float alpha = animatedAlpha.getOrDefault(ref.id(), 1f);
            if (ref.style() == rootBackgroundStyle) {
                rootBackgroundStyle.setBounds(0, 0, base.getWidth(), base.getHeight());
                rootBackgroundStyle.setCornerRadii(base.getCorners());
                rootBackgroundStyle.setAlpha(alpha);
            } else {
                ref.style().setAlpha(alpha);
            }
        }
    }

    private void applyRadius(String id, SceneStyle style) {
        style.setCornerRadii(cornersFor(id, style.getWidth(), style.getHeight()));
    }

    private Corners cornersFor(String id, float width, float height) {
        RadiusDoc doc = radiusById.get(id);
        if (doc instanceof RadiusDoc.PerCorner corners) {
            return corners.resolve(document.scale() * scaleMultiplier, Math.min(width, height))
                    .clamped(width, height);
        }
        if (doc instanceof RadiusDoc.Percent(float percent1)) {
            return Corners.all(Math.max(0, Math.min(width, height) * percent1 / 100f))
                    .clamped(width, height);
        }
        Corners corners = doc instanceof RadiusDoc.Fixed
                ? fixedRadii.getOrDefault(id, Corners.NONE)
                : autoRadii.getOrDefault(id, Corners.NONE);
        return corners.clamped(width, height);
    }

    private void rebuild() {
        radiusById.clear();
        autoRadii.clear();
        fixedRadii.clear();
        fontSizes.clear();
        subFontSizes.clear();
        lineSpacings.clear();
        animations.clear();
        textSpecs.clear();
        lyricsColor = null;
        lyricsHighlightColor = null;
        lyricsTranslationColor = null;

        List<PendingAnim> pending = new ArrayList<>();
        List<PendingBackground> pendingBackgrounds = new ArrayList<>();
        LayoutSlotRegistry slots = new LayoutSlotRegistry();
        float effectiveScale = document.scale() * scaleMultiplier;
        // Elements parked in the unused list still have renderers configured, so keep safe defaults.
        for (HudElementKind kind : HudElementKind.values()) {
            fontSizes.put(kind.id(), defaultFont(kind) * effectiveScale);
            subFontSizes.put(kind.id(), DEFAULT_SUB_LYRICS_FONT * effectiveScale);
            lineSpacings.put(kind.id(), DEFAULT_LINE_SPACING * effectiveScale);
        }
        LayoutSpec spec = build(document.root(), Chain.ROOT, effectiveScale, slots,
                FlexDirection.COLUMN, pending, pendingBackgrounds);
        SizeSpec rootWidthSpec = sizeOf(document.root().style().width(), effectiveScale);
        rootHasFixedWidth = rootWidthSpec.mode() == SizeSpec.Mode.FIXED;
        rootWidth = rootWidthSpec.value();
        tree = LayoutCompiler.compile(spec, slots);
        tree.invalidate();
        for (PendingAnim anim : pending) {
            LayoutNode node = tree.node(anim.id);
            if (node == null) {
                continue;
            }
            List<SceneStyle> styles = new ArrayList<>(anim.leafIds.size());
            for (String leafId : anim.leafIds) {
                SceneStyle style = leafStyles.get(leafId);
                if (style != null) {
                    styles.add(style);
                }
            }
            ElementAnimator animator = animatorById.computeIfAbsent(anim.id, key -> new ElementAnimator());
            animations.add(new AnimEntry(anim.condition, node, anim.horizontal, styles, animator,
                    anim.baseVisible, anim.followNatural));
        }
        backgrounds.clear();
        String rootId = document.root().id();
        for (PendingBackground background : pendingBackgrounds) {
            SceneStyle style = background.id.equals(rootId) ? rootBackgroundStyle
                    : boxStyles.get(background.id);
            if (style != null) {
                backgrounds.add(new BackgroundRef(background.id, style, background.doc));
            }
        }
    }

    private LayoutSpec build(NodeDoc node, Chain chain, float scale, LayoutSlotRegistry slots,
                             FlexDirection parentDirection, List<PendingAnim> pending,
                             List<PendingBackground> pendingBackgrounds) {
        StyleDoc style = node.style();
        // Padding only insets a box's children; a leaf has none, so it is neither shown nor applied.
        Insets padding = node instanceof NodeDoc.LeafDoc ? Insets.NONE
                : insets(style, "padding", scale);
        Insets margin = insets(style, "margin", scale);
        SizeSpec width = sizeOf(style.width(), scale);
        SizeSpec height = sizeOf(style.height(), scale);
        BoxStyleSpec boxStyle = new BoxStyleSpec(
                padding, margin,
                style.length("gap", 0).toPx(scale),
                width, height,
                style.number("grow", 0f), style.number("shrink", 0f),
                style.number("aspectRatio", 0f),
                style.alignItems(), style.justifyContent(), style.alignSelf(),
                style.bool("visible", true),
                minOf(style, "minWidth", style.width(), scale),
                maxOf(style, "maxWidth", style.width(), scale),
                minOf(style, "minHeight", style.height(), scale),
                maxOf(style, "maxHeight", style.height(), scale));

        String id = node.id();
        RadiusDoc radiusDoc = style.radius();
        radiusById.put(id, radiusDoc);
        if (radiusDoc instanceof RadiusDoc.Auto) {
            autoRadii.put(id, chain.corners());
        } else if (radiusDoc instanceof RadiusDoc.Fixed fixed) {
            fixedRadii.put(id, scaled(fixed, scale));
        }
        String visibleWhen = style.text("visibleWhen");
        // Every non-root node follows its own visibility transition; root only when it has a
        // visibleWhen, so the layout root is not resized by an animator.
        boolean rootNode = document != null && node.id().equals(document.root().id());
        if (parentDirection != null && (!rootNode || visibleWhen != null)) {
            List<String> animatedLeafIds = new ArrayList<>();
            collectLeafIds(node, animatedLeafIds);
            SizeDoc mainSize = parentDirection == FlexDirection.ROW ? style.width() : style.height();
            boolean follow = mainSize.mode() == SizeSpec.Mode.WRAP_CONTENT
                    && style.number("grow", 0f) <= 0f
                    && style.number("aspectRatio", 0f) <= 0f;
            pending.add(new PendingAnim(id, HudCondition.parse(visibleWhen), parentDirection == FlexDirection.ROW,
                    animatedLeafIds, style.bool("visible", true), follow));
        }

        SceneStyle target = targetFor(node, id);
        if (node instanceof NodeDoc.LeafDoc leaf) {
            float fontSize = style.length("fontSize", defaultFont(leaf.kind())).toPx(scale);
            fontSizes.put(leaf.id(), fontSize);
            subFontSizes.put(leaf.id(), style.length("subFontSize", DEFAULT_SUB_LYRICS_FONT).toPx(scale));
            lineSpacings.put(leaf.id(), style.length("lineSpacing", DEFAULT_LINE_SPACING).toPx(scale));
            slots.register(leaf.id(), target, measureFor(leaf, scale, fontSize));
            if (leaf.kind().isText()) {
                textSpecs.add(new TextSpec(leaf.id(), templateOf(style), target, fontSize,
                        style.textAlign(), style.color("textColor"), style.bool("marquee", true)));
            } else if (leaf.kind() == HudElementKind.LYRICS) {
                lyricsColor = style.color("lyricsColor");
                lyricsHighlightColor = style.color("lyricsHighlightColor");
                lyricsTranslationColor = style.color("lyricsTranslationColor");
            }
            return new LeafSpec(leaf.id(), boxStyle);
        }

        NodeDoc.BoxDoc box = (NodeDoc.BoxDoc) node;
        slots.registerBox(box.id(), target);
        BackgroundDoc background = style.background();
        if (background != null) {
            pendingBackgrounds.add(new PendingBackground(box.id(), background));
        }
        boolean fixedRadius = radiusDoc instanceof RadiusDoc.Fixed;
        Chain baseChain = fixedRadius
                ? new Chain(scaled(radiusDoc, scale).max(), 0, 0, 0, 0) : chain;
        List<LayoutSpec> children = new ArrayList<>(box.children().size());
        for (NodeDoc child : box.children()) {
            Insets childMargin = insets(child.style(), "margin", scale);
            Chain childChain = baseChain.inset(
                    padding.left() + childMargin.left(),
                    padding.top() + childMargin.top(),
                    padding.right() + childMargin.right(),
                    padding.bottom() + childMargin.bottom());
            children.add(build(child, childChain, scale, slots, box.direction(), pending,
                    pendingBackgrounds));
        }
        return new BoxSpec(box.direction(), box.id(), boxStyle, children);
    }

    private static void collectLeafIds(NodeDoc node, List<String> out) {
        if (node instanceof NodeDoc.LeafDoc leaf) {
            out.add(leaf.id());
            return;
        }
        for (NodeDoc child : ((NodeDoc.BoxDoc) node).children()) {
            collectLeafIds(child, out);
        }
    }

    private SceneStyle targetFor(NodeDoc node, String id) {
        if (node instanceof NodeDoc.LeafDoc leaf) {
            return leafStyles.computeIfAbsent(leaf.id(), key -> {
                SceneStyle style = new SceneStyle(0, 0, 0, 0, 0);
                style.setParent(base);
                return style;
            });
        }
        if (document != null && id.equals(document.root().id())) {
            boxStyles.put(id, base);
            return base;
        }
        return boxStyles.computeIfAbsent(id, key -> {
            SceneStyle style = new SceneStyle(0, 0, 0, 0, 0);
            style.setParent(base);
            return style;
        });
    }

    private MeasureFunction measureFor(NodeDoc.LeafDoc leaf, float scale, float fontSize) {
        StyleDoc style = leaf.style();
        return switch (leaf.kind()) {
            case TEXT -> (width, height) -> {
                float textWidth = metrics.displayWidth(textResolver.apply(templateOf(style)), fontSize);
                return new Size(Math.max(0, textWidth), fontSize);
            };
            case LYRICS -> (width, height) -> {
                float line1 = style.length("fontSize", HudElementKind.LYRICS.defaultFontSize()).toPx(scale);
                float line2 = style.length("subFontSize", DEFAULT_SUB_LYRICS_FONT).toPx(scale);
                float spacing = style.length("lineSpacing", DEFAULT_LINE_SPACING).toPx(scale);
                return new Size(0, metrics.lyricsHeight(line1, line2, spacing));
            };
            default -> null;
        };
    }

    private static String templateOf(StyleDoc style) {
        String template = style.template();
        return template == null ? "" : template;
    }

    private static float defaultFont(HudElementKind kind) {
        return kind.defaultFontSize();
    }

    private static Corners scaled(RadiusDoc radius, float scale) {
        if (radius instanceof RadiusDoc.Fixed(Corners corners)) {
            return new Corners(corners.topLeft() * scale, corners.topRight() * scale,
                    corners.bottomRight() * scale, corners.bottomLeft() * scale);
        }
        return Corners.NONE;
    }

    private Insets insets(StyleDoc style, String key, float scale) {
        InsetsDoc insets = style.insets(key);
        return new Insets(insets.left().toPx(scale), insets.top().toPx(scale),
                insets.right().toPx(scale), insets.bottom().toPx(scale));
    }

    private static SizeSpec sizeOf(SizeDoc size, float scale) {
        float value = size.value() == null ? 0 : size.value().toPx(scale);
        return new SizeSpec(size.mode(), value);
    }

    private static float minOf(StyleDoc style, String key, SizeDoc size, float scale) {
        if (size.min() != null) {
            return size.min().toPx(scale);
        }
        Length length = style.length(key);
        return length == null ? 0 : length.toPx(scale);
    }

    private static float maxOf(StyleDoc style, String key, SizeDoc size, float scale) {
        if (size.max() != null) {
            return size.max().toPx(scale);
        }
        Length length = style.length(key);
        return length == null ? Float.MAX_VALUE : length.toPx(scale);
    }

    /** Insets accumulated from the nearest fixed-radius ancestor, used by {@code radius: auto}. */
    private record Chain(float radius, float left, float top, float right, float bottom) {
        static final Chain ROOT = new Chain(0, 0, 0, 0, 0);

        Chain inset(float dl, float dt, float dr, float db) {
            return new Chain(radius, left + dl, top + dt, right + dr, bottom + db);
        }

        Corners corners() {
            return new Corners(
                    Math.max(0, radius - Math.max(left, top)),
                    Math.max(0, radius - Math.max(right, top)),
                    Math.max(0, radius - Math.max(right, bottom)),
                    Math.max(0, radius - Math.max(left, bottom)));
        }
    }
}
