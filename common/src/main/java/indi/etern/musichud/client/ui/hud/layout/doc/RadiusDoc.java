package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.Corners;
import org.jetbrains.annotations.Nullable;

/** Radii for boxes, covers and progress bars. Even a transparent box can supply an automatic radius. */
public sealed interface RadiusDoc {
    RadiusDoc AUTO = new Auto();

    /** {@code 50%} means half of the smaller side. */
    record Percent(float percent) implements RadiusDoc {
    }

    /** Corner radii in design units. */
    record Fixed(Corners corners) implements RadiusDoc {
    }

    record Value(float amount, boolean percent) {
        public static @Nullable Value parse(String raw) {
            String text = raw.trim();
            if (text.endsWith("%")) {
                try {
                    float amount = Float.parseFloat(text.substring(0, text.length() - 1));
                    return Float.isFinite(amount) && amount >= 0 ? new Value(amount, true) : null;
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
            Length length = Length.parse(text);
            return length != null && length.unit() == Length.Unit.DU && Float.isFinite(length.value())
                    && length.value() >= 0 ? new Value(length.value(), false) : null;
        }

        public float resolve(float scale, float shortSide) {
            return percent ? shortSide * (amount / 100f) : amount * scale;
        }
    }

    record PerCorner(Value topLeft, Value topRight, Value bottomRight, Value bottomLeft) implements RadiusDoc {
        public Corners resolve(float scale, float shortSide) {
            return new Corners(topLeft.resolve(scale, shortSide), topRight.resolve(scale, shortSide),
                    bottomRight.resolve(scale, shortSide), bottomLeft.resolve(scale, shortSide));
        }
    }

    static RadiusDoc of(Value tl, Value tr, Value br, Value bl) {
        if (!tl.percent && !tr.percent && !br.percent && !bl.percent) {
            return new Fixed(new Corners(tl.amount, tr.amount, br.amount, bl.amount));
        }
        if (tl.percent && tl.equals(tr) && tl.equals(br) && tl.equals(bl)) {
            return new Percent(tl.amount);
        }
        return new PerCorner(tl, tr, br, bl);
    }

    default Value[] values() {
        return switch (this) {
            case Fixed(Corners corners) -> new Value[]{new Value(corners.topLeft(), false),
                    new Value(corners.topRight(), false), new Value(corners.bottomRight(), false),
                    new Value(corners.bottomLeft(), false)};
            case Percent(float percent) -> {
                Value value = new Value(percent, true);
                yield new Value[]{value, value, value, value};
            }
            case PerCorner(Value tl, Value tr, Value br, Value bl) -> new Value[]{tl, tr, br, bl};
            case Auto ignored -> throw new IllegalStateException("Automatic radius has no explicit values");
        };
    }

    record Auto() implements RadiusDoc {
    }
}
