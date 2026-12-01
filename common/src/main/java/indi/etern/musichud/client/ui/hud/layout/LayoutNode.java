package indi.etern.musichud.client.ui.hud.layout;

import lombok.Getter;
import lombok.Setter;

/**
 * One node of the HUD layout tree. Subclasses resolve their own main and cross axis; the base holds
 * the box style, the measured size and the optional {@link LayoutTarget} that receives the bounds.
 * Size overrides are written per frame by the visibility animator.
 */
public abstract class LayoutNode {
    protected Insets padding = Insets.NONE;
    protected Insets margin = Insets.NONE;
    protected float gap;
    protected SizeSpec.Mode widthMode = SizeSpec.Mode.WRAP_CONTENT;
    protected float widthValue;
    protected SizeSpec.Mode heightMode = SizeSpec.Mode.WRAP_CONTENT;
    protected float heightValue;
    protected float flexGrow;
    protected float flexShrink;
    protected float aspectRatio;
    protected AlignItems alignItems = AlignItems.START;
    protected JustifyContent justifyContent = JustifyContent.START;
    protected AlignSelf alignSelf = AlignSelf.AUTO;
    @Getter
    @Setter
    protected boolean visible = true;
    /** 0..1 presence along the parent's main axis; the visibility animator writes it per frame. */
    @Getter
    @Setter
    protected float flowProgress = 1f;
    protected float minWidth;
    protected float maxWidth = Float.MAX_VALUE;
    protected float minHeight;
    protected float maxHeight = Float.MAX_VALUE;
    @Getter
    protected float x;
    @Getter
    protected float y;
    protected float measuredWidth;
    protected float measuredHeight;
    protected float resolvedMain;
    protected float widthOverride = Float.NaN;
    protected float heightOverride = Float.NaN;
    @Getter
    @Setter
    protected String id;
    @Setter
    protected LayoutTarget target;

    public void apply(BoxStyleSpec style) {
        padding = style.padding();
        margin = style.margin();
        gap = style.gap();
        widthMode = style.width().mode();
        widthValue = style.width().value();
        heightMode = style.height().mode();
        heightValue = style.height().value();
        flexGrow = style.flexGrow();
        flexShrink = style.flexShrink();
        aspectRatio = style.aspectRatio();
        alignItems = style.alignItems();
        justifyContent = style.justifyContent();
        alignSelf = style.alignSelf();
        visible = style.visible();
        minWidth = style.minWidth();
        maxWidth = style.maxWidth();
        minHeight = style.minHeight();
        maxHeight = style.maxHeight();
    }

    public void setWidth(float width) {
        widthMode = SizeSpec.Mode.FIXED;
        widthValue = width;
    }

    public void setHeight(float height) {
        heightMode = SizeSpec.Mode.FIXED;
        heightValue = height;
    }

    public void setSizeOverrides(float widthOverride, float heightOverride) {
        this.widthOverride = widthOverride;
        this.heightOverride = heightOverride;
    }

    public void clearSizeOverrides() {
        widthOverride = Float.NaN;
        heightOverride = Float.NaN;
    }

    public boolean isLayoutVisible() {
        return visible;
    }

    /** Non-zero (including negative) padding: the box deliberately insets or overhangs its content. */
    public boolean hasPadding() {
        return padding.left() != 0 || padding.top() != 0
                || padding.right() != 0 || padding.bottom() != 0;
    }

    /** Measures the root: {@code wrap} sizes come from content, {@code match} from the available space. */
    public final void measureRoot(float availableWidth, float availableHeight) {
        float width = switch (widthMode) {
            case FIXED -> widthValue;
            case WRAP_CONTENT -> intrinsicWidth(availableWidth, availableHeight);
            case MATCH_PARENT -> availableWidth;
        };
        float height = switch (heightMode) {
            case FIXED -> heightValue;
            case WRAP_CONTENT -> intrinsicHeight(availableWidth, availableHeight);
            case MATCH_PARENT -> availableHeight;
        };
        measure(width, height);
    }

    public abstract void measure(float width, float height);

    public abstract void arrange(float x, float y);

    protected final void setMeasuredSize(float width, float height) {
        measuredWidth = Float.isNaN(widthOverride)
                ? clampTo(width, minWidth, maxWidth) : Math.max(0, widthOverride);
        measuredHeight = Float.isNaN(heightOverride)
                ? clampTo(height, minHeight, maxHeight) : Math.max(0, heightOverride);
    }

    /** {@link Math#clamp} throws on an inverted range, e.g. a document with min above max. */
    protected static float clampTo(float value, float min, float max) {
        return Math.clamp(value, min, Math.max(min, max));
    }

    protected final float outerMain(boolean row) {
        float progress = flowProgress;
        return (row ? measuredWidth : measuredHeight) + (row
                ? (margin.left() + margin.right()) * progress
                : (margin.top() + margin.bottom()) * progress);
    }

    protected final void publishBounds() {
        if (target != null) {
            target.setBounds(x, y, measuredWidth, measuredHeight);
        }
    }

    protected final float outerIntrinsicWidth(float availableWidth, float availableHeight,
                                              float marginScale) {
        float marginWidth = (margin.left() + margin.right()) * marginScale;
        if (!Float.isNaN(widthOverride)) {
            return Math.max(0, widthOverride) + marginWidth;
        }
        if (widthMode == SizeSpec.Mode.MATCH_PARENT) {
            return marginWidth;
        }
        float intrinsic = clampTo(intrinsicWidth(availableWidth, availableHeight), minWidth, maxWidth);
        return intrinsic + marginWidth;
    }

    protected final float outerIntrinsicHeight(float availableWidth, float availableHeight,
                                               float marginScale) {
        float marginHeight = (margin.top() + margin.bottom()) * marginScale;
        if (!Float.isNaN(heightOverride)) {
            return Math.max(0, heightOverride) + marginHeight;
        }
        if (heightMode == SizeSpec.Mode.MATCH_PARENT) {
            return marginHeight;
        }
        float intrinsic = clampTo(intrinsicHeight(availableWidth, availableHeight), minHeight, maxHeight);
        return intrinsic + marginHeight;
    }

    protected float intrinsicWidth(float availableWidth, float availableHeight) {
        return widthMode == SizeSpec.Mode.FIXED ? widthValue : 0;
    }

    protected float intrinsicHeight(float availableWidth, float availableHeight) {
        return heightMode == SizeSpec.Mode.FIXED ? heightValue : 0;
    }

    /** Cross size already resolved by the parent (border-box), used for aspect-ratio children. */
    float intrinsicWidth(float availableWidth, float availableHeight, float crossHint) {
        return intrinsicWidth(availableWidth, availableHeight);
    }

    float intrinsicHeight(float availableWidth, float availableHeight, float crossHint) {
        return intrinsicHeight(availableWidth, availableHeight);
    }

    public float getWidth() {
        return measuredWidth;
    }

    public float getHeight() {
        return measuredHeight;
    }
}
