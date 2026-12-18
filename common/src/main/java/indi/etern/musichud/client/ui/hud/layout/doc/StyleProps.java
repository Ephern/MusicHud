package indi.etern.musichud.client.ui.hud.layout.doc;

import java.util.List;

/** Property names of the document style map; drives reading, validation and the editor inspector. */
public final class StyleProps {
    public enum Kind {
        LENGTH,
        INSETS,
        SIZE,
        NUMBER,
        BOOLEAN,
        ENUM,
        RADIUS,
        TEXT,
        COLOR,
        BACKGROUND
    }

    public enum Scope {
        BOTH,
        BOX,
        LEAF
    }

    public record Prop(String name, Kind kind, Scope scope) {
    }

    public static final List<Prop> ALL = List.of(
            new Prop("width", Kind.SIZE, Scope.BOTH),
            new Prop("height", Kind.SIZE, Scope.BOTH),
            new Prop("minWidth", Kind.LENGTH, Scope.BOTH),
            new Prop("maxWidth", Kind.LENGTH, Scope.BOTH),
            new Prop("minHeight", Kind.LENGTH, Scope.BOTH),
            new Prop("maxHeight", Kind.LENGTH, Scope.BOTH),
            new Prop("padding", Kind.INSETS, Scope.BOTH),
            new Prop("margin", Kind.INSETS, Scope.BOTH),
            new Prop("gap", Kind.LENGTH, Scope.BOX),
            new Prop("grow", Kind.NUMBER, Scope.BOTH),
            new Prop("shrink", Kind.NUMBER, Scope.BOTH),
            new Prop("aspectRatio", Kind.NUMBER, Scope.BOTH),
            new Prop("alignItems", Kind.ENUM, Scope.BOX),
            new Prop("justifyContent", Kind.ENUM, Scope.BOX),
            new Prop("alignSelf", Kind.ENUM, Scope.BOTH),
            new Prop("visible", Kind.BOOLEAN, Scope.BOTH),
            new Prop("radius", Kind.RADIUS, Scope.BOTH),
            new Prop("background", Kind.BACKGROUND, Scope.BOX),
            new Prop("fontSize", Kind.LENGTH, Scope.LEAF),
            new Prop("subFontSize", Kind.LENGTH, Scope.LEAF),
            new Prop("lineSpacing", Kind.LENGTH, Scope.LEAF),
            new Prop("template", Kind.TEXT, Scope.LEAF),
            new Prop("marquee", Kind.BOOLEAN, Scope.LEAF),
            new Prop("textAlign", Kind.ENUM, Scope.LEAF),
            new Prop("textColor", Kind.COLOR, Scope.LEAF),
            new Prop("lyricsColor", Kind.COLOR, Scope.LEAF),
            new Prop("lyricsHighlightColor", Kind.COLOR, Scope.LEAF),
            new Prop("lyricsTranslationColor", Kind.COLOR, Scope.LEAF),
            new Prop("visibleWhen", Kind.TEXT, Scope.BOTH));

    private StyleProps() {
    }

    public static Prop byName(String name) {
        for (Prop prop : ALL) {
            if (prop.name().equals(name)) {
                return prop;
            }
        }
        return null;
    }

    public static boolean allows(String name, boolean box) {
        Prop prop = byName(name);
        return prop != null && (prop.scope() == Scope.BOTH
                || prop.scope() == (box ? Scope.BOX : Scope.LEAF));
    }
}
