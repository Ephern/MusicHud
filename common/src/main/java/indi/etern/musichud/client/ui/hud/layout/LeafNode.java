package indi.etern.musichud.client.ui.hud.layout;

public final class LeafNode extends LayoutNode {
    private final MeasureFunction measureFunction;

    public LeafNode(MeasureFunction measureFunction) {
        this.measureFunction = measureFunction;
    }

    @Override
    public void measure(float width, float height) {
        setMeasuredSize(width, height);
    }

    @Override
    public void arrange(float x, float y) {
        this.x = x;
        this.y = y;
        publishBounds();
    }

    @Override
    protected float intrinsicWidth(float availableWidth, float availableHeight) {
        if (widthMode == SizeSpec.Mode.FIXED) {
            return widthValue;
        }
        if (measureFunction == null) {
            return 0;
        }
        return measureFunction.measure(availableWidth, availableHeight).width();
    }

    @Override
    protected float intrinsicHeight(float availableWidth, float availableHeight) {
        if (heightMode == SizeSpec.Mode.FIXED) {
            return heightValue;
        }
        if (measureFunction == null) {
            return 0;
        }
        return measureFunction.measure(availableWidth, availableHeight).height();
    }
}
