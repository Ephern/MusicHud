package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.AlignItems;
import indi.etern.musichud.client.ui.hud.layout.AlignSelf;
import indi.etern.musichud.client.ui.hud.layout.JustifyContent;
import indi.etern.musichud.client.ui.hud.layout.SizeSpec;
import indi.etern.musichud.client.ui.hud.layout.TextAlign;

import java.util.Map;

/**
 * Style of one layout node as written in the document. Absent keys fall back to the resolver
 * defaults, so the raw map stays the single source for reading, writing and the editor.
 */
public final class StyleDoc {
    public static final StyleDoc EMPTY = new StyleDoc(Map.of());

    private final Map<String, Object> values;

    private StyleDoc(Map<String, Object> values) {
        this.values = values;
    }

    public static StyleDoc of(Map<String, Object> values) {
        return values.isEmpty() ? EMPTY : new StyleDoc(Map.copyOf(values));
    }

    public Map<String, Object> values() {
        return values;
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StyleDoc other && values.equals(other.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    public Length length(String key, float fallback) {
        Object value = values.get(key);
        return value instanceof Length length ? length : Length.du(fallback);
    }

    public Length length(String key) {
        Object value = values.get(key);
        return value instanceof Length length ? length : null;
    }

    public InsetsDoc insets(String key) {
        Object value = values.get(key);
        return value instanceof InsetsDoc insets ? insets : InsetsDoc.NONE;
    }

    public StyleDoc with(String key, Object value) {
        Map<String, Object> copy = new java.util.LinkedHashMap<>(values);
        copy.put(key, value);
        return new StyleDoc(Map.copyOf(copy));
    }

    public StyleDoc without(String key) {
        if (!values.containsKey(key)) {
            return this;
        }
        Map<String, Object> copy = new java.util.LinkedHashMap<>(values);
        copy.remove(key);
        return copy.isEmpty() ? EMPTY : new StyleDoc(Map.copyOf(copy));
    }

    public SizeDoc size(String key, SizeDoc fallback) {
        Object value = values.get(key);
        return value instanceof SizeDoc size ? size : fallback;
    }

    public float number(String key, float fallback) {
        Object value = values.get(key);
        return value instanceof Number number ? number.floatValue() : fallback;
    }

    public boolean bool(String key, boolean fallback) {
        Object value = values.get(key);
        return value instanceof Boolean flag ? flag : fallback;
    }

    public <E extends Enum<E>> E choice(String key, Class<E> type, E fallback) {
        Object value = values.get(key);
        return type.isInstance(value) ? type.cast(value) : fallback;
    }

    public String text(String key) {
        Object value = values.get(key);
        return value instanceof String text ? text : null;
    }

    public RadiusDoc radius() {
        Object value = values.get("radius");
        return value instanceof RadiusDoc radius ? radius : RadiusDoc.AUTO;
    }

    /** {@code null} when this box has no backdrop. */
    public BackgroundDoc background() {
        Object value = values.get("background");
        return value instanceof BackgroundDoc background ? background : null;
    }

    public SizeDoc width() {
        return size("width", SizeDoc.WRAP);
    }

    public SizeDoc height() {
        return size("height", SizeDoc.WRAP);
    }

    public AlignItems alignItems() {
        return choice("alignItems", AlignItems.class, AlignItems.START);
    }

    public JustifyContent justifyContent() {
        return choice("justifyContent", JustifyContent.class, JustifyContent.START);
    }

    public AlignSelf alignSelf() {
        return choice("alignSelf", AlignSelf.class, AlignSelf.AUTO);
    }

    public TextAlign textAlign() {
        return choice("textAlign", TextAlign.class, TextAlign.LEFT);
    }

    /** ARGB color of a color property, or {@code null} when the property is absent. */
    public ColorDoc color(String key) {
        Object value = values.get(key);
        return value instanceof ColorDoc color ? color : null;
    }

    /** Template of a text element; {@code null} when unset. */
    public String template() {
        return text("template");
    }

    public static SizeSpec.Mode mode(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(java.util.Locale.ROOT)) {
            case "fixed" -> SizeSpec.Mode.FIXED;
            case "wrap", "wrap_content", "wrapcontent", "auto", "content" -> SizeSpec.Mode.WRAP_CONTENT;
            case "match", "match_parent", "matchparent", "fill" -> SizeSpec.Mode.MATCH_PARENT;
            default -> null;
        };
    }
}
