package indi.etern.musichud.client.ui.hud.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Single-axis flex container. Children are measured along the direction, overflowing children shrink
 * down to their min size, and leftover main-axis space is split by flex grow.
 */
public class FlexBox extends LayoutNode {
    private static final float EPSILON = 0.01f;

    private final FlexDirection direction;
    private final List<LayoutNode> children = new ArrayList<>();
    private final List<LayoutNode> visibleChildren = new ArrayList<>();
    /** Guards the wrap-cross probe so aspect-ratio children cannot recurse main <-> cross. */
    private boolean resolvingCross;

    public FlexBox(FlexDirection direction) {
        this.direction = direction;
    }

    public FlexBox add(LayoutNode child) {
        children.add(child);
        return this;
    }

    public List<LayoutNode> children() {
        return children;
    }

    @Override
    public void measure(float width, float height) {
        setMeasuredSize(width, height);
        measureChildren();
    }

    @Override
    protected float intrinsicWidth(float availableWidth, float availableHeight) {
        return intrinsicAlong(true, availableWidth, availableHeight, Float.NaN);
    }

    @Override
    protected float intrinsicHeight(float availableWidth, float availableHeight) {
        return intrinsicAlong(false, availableWidth, availableHeight, Float.NaN);
    }

    @Override
    float intrinsicWidth(float availableWidth, float availableHeight, float crossHint) {
        return intrinsicAlong(true, availableWidth, availableHeight, crossHint);
    }

    @Override
    float intrinsicHeight(float availableWidth, float availableHeight, float crossHint) {
        return intrinsicAlong(false, availableWidth, availableHeight, crossHint);
    }

    /** Row: width sums and height maxes; column is the mirror image. */
    private float intrinsicAlong(boolean measuringWidth, float availableWidth, float availableHeight,
                                 float crossHint) {
        boolean row = direction == FlexDirection.ROW;
        boolean sumAxis = row == measuringWidth;
        // Children are measured with this box's inner cross size so nested aspect ratios resolve.
        // A wrap cross axis is resolved from the content first, so an aspect-ratio child can use
        // the eventual cross size instead of falling back to its (often zero) intrinsic size.
        float innerOther;
        float childWidth;
        float childHeight;
        if (measuringWidth) {
            innerOther = Float.isNaN(crossHint)
                    ? definiteInnerHeight(availableHeight)
                    : Math.max(0f, crossHint - padding.top() - padding.bottom());
            if (Float.isNaN(innerOther)) {
                innerOther = crossInnerHeight(availableWidth, availableHeight);
            }
            childWidth = availableWidth;
            childHeight = Float.isNaN(innerOther) ? availableHeight : innerOther;
        } else {
            innerOther = Float.isNaN(crossHint)
                    ? definiteInnerWidth(availableWidth, availableHeight)
                    : Math.max(0f, crossHint - padding.left() - padding.right());
            if (Float.isNaN(innerOther)) {
                innerOther = crossInnerWidth(availableWidth, availableHeight);
            }
            childWidth = innerOther;
            childHeight = availableHeight;
        }
        float sum = 0;
        float max = 0;
        float gaps = 0;
        boolean first = true;
        for (LayoutNode child : children) {
            if (!child.isLayoutVisible()) {
                continue;
            }
            float size = outerAlong(child, measuringWidth, sumAxis, innerOther,
                    childWidth, childHeight);
            if (sumAxis) {
                if (!first) {
                    gaps += gap * child.flowProgress;
                }
                sum += size;
            } else {
                max = Math.max(max, size);
            }
            first = false;
        }
        float content = sumAxis ? sum + gaps : max;
        return content + (measuringWidth
                ? padding.left() + padding.right() : padding.top() + padding.bottom());
    }

    /** Cross-size probe used while the main axis is wrap; nested calls must not probe back. */
    private float crossInnerHeight(float availableWidth, float availableHeight) {
        if (resolvingCross) {
            return Float.NaN;
        }
        resolvingCross = true;
        try {
            return intrinsicHeight(availableWidth, availableHeight)
                    - padding.top() - padding.bottom();
        } finally {
            resolvingCross = false;
        }
    }

    private float crossInnerWidth(float availableWidth, float availableHeight) {
        if (resolvingCross) {
            return Float.NaN;
        }
        resolvingCross = true;
        try {
            return intrinsicWidth(availableWidth, availableHeight)
                    - padding.left() - padding.right();
        } finally {
            resolvingCross = false;
        }
    }

    private float definiteInnerWidth(float availableWidth, float availableHeight) {
        float width = switch (widthMode) {
            case FIXED -> widthValue;
            case MATCH_PARENT -> availableWidth - margin.left() - margin.right();
            case WRAP_CONTENT -> resolvingCross
                    ? Float.NaN : intrinsicWidth(availableWidth, availableHeight);
        };
        return width - padding.left() - padding.right();
    }

    private float definiteInnerHeight(float availableHeight) {
        return switch (heightMode) {
            case FIXED -> heightValue - padding.top() - padding.bottom();
            case MATCH_PARENT -> availableHeight - margin.top() - margin.bottom()
                    - padding.top() - padding.bottom();
            case WRAP_CONTENT -> Float.NaN;
        };
    }

    /** One child's contribution to the axis being measured, including margins. */
    private float outerAlong(LayoutNode child, boolean alongWidth, boolean sumAxis,
                             float innerOther, float availableWidth, float availableHeight) {
        SizeSpec.Mode mode = alongWidth ? child.widthMode : child.heightMode;
        // Only the parent's main axis is animated, so cross-axis margins stay at full size.
        boolean onMainAxis = alongWidth == (direction == FlexDirection.ROW);
        float progress = onMainAxis ? child.flowProgress : 1f;
        float marginStart = (alongWidth ? child.margin.left() : child.margin.top()) * progress;
        float marginEnd = (alongWidth ? child.margin.right() : child.margin.bottom()) * progress;
        // The animator owns this axis while a size override is active; intrinsic wrap sizes must
        // follow the same value as the second measuring pass.
        float override = alongWidth ? child.widthOverride : child.heightOverride;
        if (!Float.isNaN(override)) {
            return Math.max(0f, override) + marginStart + marginEnd;
        }
        if (mode == SizeSpec.Mode.FIXED) {
            return (alongWidth ? child.widthValue : child.heightValue) + marginStart + marginEnd;
        }
        if (mode == SizeSpec.Mode.MATCH_PARENT) {
            if (!sumAxis) {
                // The container's cross size is not known while measuring this axis.
                return marginStart + marginEnd;
            }
            float derived = derivedAlong(child, alongWidth, innerOther);
            return (Float.isNaN(derived) ? 0 : derived) + marginStart + marginEnd;
        }
        float derived = derivedAlong(child, alongWidth, innerOther);
        if (!Float.isNaN(derived)) {
            return derived + marginStart + marginEnd;
        }
        return alongWidth
                ? child.outerIntrinsicWidth(availableWidth, availableHeight, progress)
                : child.outerIntrinsicHeight(availableWidth, availableHeight, progress);
    }

    /** Wrap size derived through {@code aspectRatio} from the child's other axis, or NaN. */
    private float derivedAlong(LayoutNode child, boolean alongWidth, float innerOther) {
        if (child.aspectRatio <= 0) {
            return Float.NaN;
        }
        SizeSpec.Mode otherMode = alongWidth ? child.heightMode : child.widthMode;
        float other;
        if (otherMode == SizeSpec.Mode.FIXED) {
            other = alongWidth ? child.heightValue : child.widthValue;
        } else {
            boolean otherIsCross = alongWidth == (direction == FlexDirection.ROW);
            if (Float.isNaN(innerOther) || (otherMode != SizeSpec.Mode.MATCH_PARENT
                    && !(otherIsCross && resolvedAlign(child) == AlignItems.STRETCH))) {
                return Float.NaN;
            }
            float start = alongWidth ? child.margin.top() : child.margin.left();
            float end = alongWidth ? child.margin.bottom() : child.margin.right();
            other = Math.max(0, innerOther - start - end);
        }
        float size = alongWidth ? other * child.aspectRatio : other / child.aspectRatio;
        float min = alongWidth ? child.minWidth : child.minHeight;
        float max = alongWidth ? child.maxWidth : child.maxHeight;
        return clampTo(size, min, max);
    }

    private void measureChildren() {
        boolean row = direction == FlexDirection.ROW;
        float innerWidth = Math.max(0, measuredWidth - padding.left() - padding.right());
        float innerHeight = Math.max(0, measuredHeight - padding.top() - padding.bottom());
        float mainAvailable = row ? innerWidth : innerHeight;
        float crossAvailable = row ? innerHeight : innerWidth;

        collectVisibleChildren();
        if (visibleChildren.isEmpty()) {
            return;
        }

        for (LayoutNode child : visibleChildren) {
            child.resolvedMain = row
                    ? resolveMainWidth(child, innerWidth, crossAvailable)
                    : resolveMainHeight(child, innerHeight, crossAvailable);
        }
        shrinkToFit(row, mainAvailable);
        distributeGrow(row, mainAvailable);

        for (LayoutNode child : visibleChildren) {
            float crossMarginStart = row ? child.margin.top() : child.margin.left();
            float crossMarginEnd = row ? child.margin.bottom() : child.margin.right();
            float cross = resolveCross(child, child.resolvedMain, crossAvailable,
                    crossMarginStart, crossMarginEnd);
            if (row) {
                child.measure(child.resolvedMain, cross);
            } else {
                child.measure(cross, child.resolvedMain);
            }
        }
    }

    private float resolveMainWidth(LayoutNode child, float parentWidth, float parentHeight) {
        // Pass 2 measures with the animator's override; grow/shrink must see the same size or the
        // sibling that absorbs the free space jumps while the animated edge eases.
        if (!Float.isNaN(child.widthOverride)) {
            return Math.max(0f, child.widthOverride);
        }
        return switch (child.widthMode) {
            case FIXED -> child.widthValue;
            case MATCH_PARENT -> {
                if (child.flexGrow > 0) {
                    yield 0;
                }
                // The parent resolved its own main size already (fixed, matched, grown or
                // stretched), so a match child fills it; only the intrinsic pass treats it as 0.
                yield Math.max(0f, parentWidth - child.margin.left() - child.margin.right());
            }
            case WRAP_CONTENT -> {
                if (child.flexGrow > 0) {
                    yield 0;
                }
                float derived = derivedMain(child, true, parentHeight);
                if (!Float.isNaN(derived)) {
                    yield derived;
                }
                float crossHint = definiteCross(child, true, parentHeight);
                yield Math.clamp(child.intrinsicWidth(parentWidth, parentHeight, crossHint),
                        child.minWidth, Math.max(child.minWidth, child.maxWidth));
            }
        };
    }

    private float resolveMainHeight(LayoutNode child, float parentHeight, float parentWidth) {
        if (!Float.isNaN(child.heightOverride)) {
            return Math.max(0f, child.heightOverride);
        }
        return switch (child.heightMode) {
            case FIXED -> child.heightValue;
            case MATCH_PARENT -> {
                if (child.flexGrow > 0) {
                    yield 0;
                }
                // The parent resolved its own main size already (fixed, matched, grown or
                // stretched), so a match child fills it; only the intrinsic pass treats it as 0.
                yield Math.max(0f, parentHeight - child.margin.top() - child.margin.bottom());
            }
            case WRAP_CONTENT -> {
                if (child.flexGrow > 0) {
                    yield 0;
                }
                float derived = derivedMain(child, false, parentWidth);
                if (!Float.isNaN(derived)) {
                    yield derived;
                }
                float crossHint = definiteCross(child, false, parentWidth);
                yield Math.clamp(child.intrinsicHeight(parentWidth, parentHeight, crossHint),
                        child.minHeight, Math.max(child.minHeight, child.maxHeight));
            }
        };
    }

    /** Main size derived through {@code aspectRatio} from a definite cross size, or NaN. */
    private float derivedMain(LayoutNode child, boolean row, float parentCross) {
        float cross = definiteCross(child, row, parentCross);
        if (Float.isNaN(cross) || cross <= 0 || child.aspectRatio <= 0) {
            return Float.NaN;
        }
        float size = row ? cross * child.aspectRatio : cross / child.aspectRatio;
        float min = row ? child.minWidth : child.minHeight;
        float max = row ? child.maxWidth : child.maxHeight;
        return clampTo(size, min, max);
    }

    /** Cross size implied by the child's style; NaN when it is content-driven. */
    private float definiteCross(LayoutNode child, boolean row, float parentCross) {
        SizeSpec.Mode mode = row ? child.heightMode : child.widthMode;
        float min = row ? child.minHeight : child.minWidth;
        float max = row ? child.maxHeight : child.maxWidth;
        if (mode == SizeSpec.Mode.FIXED) {
            return clampTo(row ? child.heightValue : child.widthValue, min, max);
        }
        if (Float.isNaN(parentCross)
                || (mode != SizeSpec.Mode.MATCH_PARENT
                        && resolvedAlign(child) != AlignItems.STRETCH)) {
            return Float.NaN;
        }
        float start = row ? child.margin.top() : child.margin.left();
        float end = row ? child.margin.bottom() : child.margin.right();
        return clampTo(Math.max(0, parentCross - start - end), min, max);
    }

    private void shrinkToFit(boolean row, float mainAvailable) {
        float overflow = usedMain(row) - mainAvailable;
        if (overflow <= EPSILON) {
            return;
        }
        float totalWeight = 0;
        for (LayoutNode child : visibleChildren) {
            if (child.flexShrink > 0 && !hasMainOverride(child, row)) {
                totalWeight += child.flexShrink * Math.max(0, child.resolvedMain);
            }
        }
        if (totalWeight <= EPSILON) {
            return;
        }
        for (LayoutNode child : visibleChildren) {
            if (hasMainOverride(child, row)) {
                continue;
            }
            float base = Math.max(0, child.resolvedMain);
            if (child.flexShrink <= 0 || base <= 0) {
                continue;
            }
            float minMain = row ? child.minWidth : child.minHeight;
            float capacity = Math.max(0, base - minMain);
            if (capacity <= EPSILON) {
                continue;
            }
            float share = overflow * (child.flexShrink * base / totalWeight);
            child.resolvedMain -= Math.min(capacity, share);
        }
    }

    private void distributeGrow(boolean row, float mainAvailable) {
        float free = mainAvailable - usedMain(row);
        if (free <= EPSILON) {
            return;
        }
        float totalGrow = 0;
        for (LayoutNode child : visibleChildren) {
            if (!hasMainOverride(child, row)) {
                totalGrow += child.flexGrow;
            }
        }
        if (totalGrow <= EPSILON) {
            return;
        }
        for (LayoutNode child : visibleChildren) {
            if (child.flexGrow > 0 && !hasMainOverride(child, row)) {
                child.resolvedMain += free * (child.flexGrow / totalGrow);
            }
        }
    }

    /** The animator owns this axis while a size override is active; flex must not redistribute it. */
    private static boolean hasMainOverride(LayoutNode child, boolean row) {
        return !Float.isNaN(row ? child.widthOverride : child.heightOverride);
    }

    private AlignItems resolvedAlign(LayoutNode child) {
        return switch (child.alignSelf) {
            case START -> AlignItems.START;
            case CENTER -> AlignItems.CENTER;
            case END -> AlignItems.END;
            case STRETCH -> AlignItems.STRETCH;
            case AUTO -> alignItems;
        };
    }

    private float resolveCross(LayoutNode child, float main, float parentCross,
                               float marginStart, float marginEnd) {
        AlignItems align = resolvedAlign(child);
        boolean row = direction == FlexDirection.ROW;
        SizeSpec.Mode crossMode = row ? child.heightMode : child.widthMode;
        float crossValue = row ? child.heightValue : child.widthValue;
        float available = Math.max(0, parentCross - marginStart - marginEnd);
        float cross;
        if (crossMode == SizeSpec.Mode.MATCH_PARENT) {
            cross = available;
        } else if (crossMode == SizeSpec.Mode.FIXED) {
            cross = crossValue;
        } else if (align == AlignItems.STRETCH) {
            cross = available;
        } else if (child.aspectRatio > 0 && main > 0) {
            cross = row ? main / child.aspectRatio : main * child.aspectRatio;
        } else {
            cross = row
                    ? child.intrinsicHeight(main, parentCross)
                    : child.intrinsicWidth(parentCross, main);
        }
        float minCross = row ? child.minHeight : child.minWidth;
        float maxCross = row ? child.maxHeight : child.maxWidth;
        return clampTo(Math.min(cross, available), minCross, maxCross);
    }

    @Override
    public void arrange(float x, float y) {
        this.x = x;
        this.y = y;
        publishBounds();

        boolean row = direction == FlexDirection.ROW;
        float innerWidth = Math.max(0, measuredWidth - padding.left() - padding.right());
        float innerHeight = Math.max(0, measuredHeight - padding.top() - padding.bottom());
        float mainSize = row ? innerWidth : innerHeight;
        float crossSize = row ? innerHeight : innerWidth;

        collectVisibleChildren();
        float usedMain = 0;
        boolean first = true;
        for (LayoutNode child : visibleChildren) {
            if (!first) {
                usedMain += gap * child.flowProgress;
            }
            usedMain += child.outerMain(row);
            first = false;
        }
        float remaining = mainSize - usedMain;
        float cursor = switch (justifyContent) {
            case START -> 0;
            case CENTER -> Math.max(0, remaining) / 2;
            case END -> remaining;
        };

        first = true;
        for (LayoutNode child : visibleChildren) {
            float progress = child.flowProgress;
            if (!first) {
                cursor += gap * progress;
            }
            float mainMarginStart = progress * (row ? child.margin.left() : child.margin.top());
            float crossMarginStart = row ? child.margin.top() : child.margin.left();
            float crossMarginEnd = row ? child.margin.bottom() : child.margin.right();
            AlignItems align = resolvedAlign(child);
            float childCross = row ? child.measuredHeight : child.measuredWidth;
            float crossStart = switch (align) {
                case START, STRETCH -> crossMarginStart;
                case CENTER -> crossMarginStart + (crossSize - crossMarginStart - crossMarginEnd - childCross) / 2;
                case END -> crossSize - crossMarginEnd - childCross;
            };
            if (row) {
                child.arrange(this.x + padding.left() + cursor + mainMarginStart,
                        this.y + padding.top() + crossStart);
            } else {
                child.arrange(this.x + padding.left() + crossStart,
                        this.y + padding.top() + cursor + mainMarginStart);
            }
            cursor += child.outerMain(row);
            first = false;
        }
    }

    private float usedMain(boolean row) {
        float used = 0;
        boolean first = true;
        for (LayoutNode child : visibleChildren) {
            if (child.isLayoutVisible()) {
                if (!first) {
                    used += gap * child.flowProgress;
                }
                used += child.resolvedMain + (row
                        ? (child.margin.left() + child.margin.right()) * child.flowProgress
                        : (child.margin.top() + child.margin.bottom()) * child.flowProgress);
                first = false;
            }
        }
        return used;
    }

    private void collectVisibleChildren() {
        visibleChildren.clear();
        for (LayoutNode child : children) {
            if (child.isLayoutVisible()) {
                visibleChildren.add(child);
            }
        }
    }
}
