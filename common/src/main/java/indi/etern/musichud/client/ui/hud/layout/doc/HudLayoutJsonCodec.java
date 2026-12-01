package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import indi.etern.musichud.client.ui.hud.layout.AlignItems;
import indi.etern.musichud.client.ui.hud.layout.AlignSelf;
import indi.etern.musichud.client.ui.hud.layout.FlexDirection;
import indi.etern.musichud.client.ui.hud.layout.JustifyContent;
import indi.etern.musichud.client.ui.hud.layout.SizeSpec;
import indi.etern.musichud.client.ui.hud.layout.TextAlign;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads and writes {@link HudLayoutDocument} as JSON. Unknown keys and bad values become issues. */
public final class HudLayoutJsonCodec {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String[] STRUCTURAL_KEYS = {"type", "id", "direction", "children"};

    public record LoadResult(HudLayoutDocument document, List<LayoutIssue> issues) {
        public boolean ok() {
            return document != null && issues.stream().noneMatch(LayoutIssue::isError);
        }

        public String firstError() {
            return issues.stream().filter(LayoutIssue::isError).findFirst()
                    .map(LayoutIssue::toString).orElse("");
        }
    }

    public LoadResult read(JsonObject json, String source) {
        List<LayoutIssue> issues = new ArrayList<>();
        String path = source == null ? "$" : source;
        int version = json.has("version") ? json.get("version").getAsInt() : HudLayoutDocument.CURRENT_VERSION;
        float scale = json.has("scale") ? json.get("scale").getAsFloat() : 1f;
        String legacyBackground = json.has("background") && json.get("background").isJsonPrimitive()
                ? json.get("background").getAsString() : null;
        JsonElement rootElement = json.get("root");
        if (rootElement == null || !rootElement.isJsonObject()) {
            issues.add(LayoutIssue.error(path + ".root", "missing root box"));
            return new LoadResult(null, issues);
        }
        NodeDoc.BoxDoc root = readBox(rootElement.getAsJsonObject(), path + ".root", issues);
        if (root == null) {
            return new LoadResult(null, issues);
        }
        HudLayoutDocument document = new HudLayoutDocument(version, scale, root,
                readUnused(json, path + ".unused", issues));
        if (legacyBackground != null) {
            // Older documents named one background box at the root; the box now owns it.
            document = HudLayoutEdits.mapNode(document, legacyBackground,
                    style -> style.background() != null ? style
                            : style.with("background", BackgroundDoc.DEFAULT));
        }
        issues.addAll(new HudLayoutValidator().validate(document));
        return new LoadResult(document, issues);
    }

    public String write(HudLayoutDocument document) {
        JsonObject json = new JsonObject();
        json.addProperty("version", document.version());
        json.add("scale", number(document.scale()));
        json.add("root", writeBox(document.root()));
        // Unused elements are editor-session state; the file only records what is placed.
        return PRETTY.toJson(json);
    }

    /** Legacy: older files could park detached elements; new saves never write this list. */
    private List<NodeDoc.LeafDoc> readUnused(JsonObject json, String path, List<LayoutIssue> issues) {
        List<NodeDoc.LeafDoc> unused = new ArrayList<>();
        JsonElement element = json.get("unused");
        if (element == null) {
            return unused;
        }
        if (!element.isJsonArray()) {
            issues.add(LayoutIssue.error(path, "expected an array"));
            return unused;
        }
        JsonArray array = element.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            String childPath = path + "[" + i + "]";
            JsonElement child = array.get(i);
            if (!child.isJsonObject()) {
                issues.add(LayoutIssue.error(childPath, "expected an object"));
                continue;
            }
            NodeDoc.LeafDoc leaf = readLeaf(child.getAsJsonObject(), childPath, issues);
            if (leaf != null) {
                unused.add(leaf);
            }
        }
        return unused;
    }

    private NodeDoc.BoxDoc readBox(JsonObject json, String path, List<LayoutIssue> issues) {
        String id = json.has("id") ? json.get("id").getAsString() : null;
        FlexDirection direction = readDirection(json, path, issues);
        StyleDoc style = readStyle(json, path, true, issues);
        List<NodeDoc> children = new ArrayList<>();
        if (json.has("children")) {
            JsonElement element = json.get("children");
            if (!element.isJsonArray()) {
                issues.add(LayoutIssue.error(path + ".children", "expected an array"));
            } else {
                JsonArray array = element.getAsJsonArray();
                for (int i = 0; i < array.size(); i++) {
                    String childPath = path + ".children[" + i + "]";
                    JsonElement child = array.get(i);
                    if (!child.isJsonObject()) {
                        issues.add(LayoutIssue.error(childPath, "expected an object"));
                        continue;
                    }
                    NodeDoc node = readNode(child.getAsJsonObject(), childPath, issues);
                    if (node != null) {
                        children.add(node);
                    }
                }
            }
        }
        if (id == null || id.isBlank()) {
            issues.add(LayoutIssue.error(path, "box needs an id"));
            return null;
        }
        return new NodeDoc.BoxDoc(id, direction, style, children);
    }

    private NodeDoc readNode(JsonObject json, String path, List<LayoutIssue> issues) {
        String type = json.has("type") ? json.get("type").getAsString().toLowerCase(Locale.ROOT) : null;
        String id = json.has("id") ? json.get("id").getAsString() : null;
        boolean leaf = "leaf".equals(type)
                || (type == null && id != null
                        && (HudElementKind.byId(id) != null || HudElementKind.legacyTemplate(id) != null));
        if (!leaf) {
            return readBox(json, path, issues);
        }
        return readLeaf(json, path, issues);
    }

    private NodeDoc.LeafDoc readLeaf(JsonObject json, String path, List<LayoutIssue> issues) {
        String id = json.has("id") ? json.get("id").getAsString() : null;
        if (id == null || id.isBlank()) {
            issues.add(LayoutIssue.error(path, "element needs an id"));
            return null;
        }
        HudElementKind kind = HudElementKind.byId(id);
        if (kind == null) {
            kind = HudElementKind.TEXT;
        }
        StyleDoc style = readStyle(json, path, false, issues);
        if (kind == HudElementKind.TEXT && style.template() == null) {
            // Documents from before text became a component keep their content.
            String legacyTemplate = HudElementKind.legacyTemplate(id);
            style = style.with("template", legacyTemplate == null ? "" : legacyTemplate);
        }
        return new NodeDoc.LeafDoc(id, kind, style);
    }

    private FlexDirection readDirection(JsonObject json, String path, List<LayoutIssue> issues) {
        String raw = json.has("direction") ? json.get("direction").getAsString() : "column";
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "row", "horizontal", "hbox" -> FlexDirection.ROW;
            case "column", "vertical", "vbox", "col" -> FlexDirection.COLUMN;
            default -> {
                issues.add(LayoutIssue.warning(path + ".direction", "unknown direction '" + raw + "', using column"));
                yield FlexDirection.COLUMN;
            }
        };
    }

    private StyleDoc readStyle(JsonObject json, String path, boolean box, List<LayoutIssue> issues) {
        Map<String, Object> values = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            String key = entry.getKey();
            if (isStructural(key)) {
                continue;
            }
            String keyPath = path + "." + key;
            if (!StyleProps.allows(key, box)) {
                issues.add(LayoutIssue.warning(keyPath, "unknown property"));
                continue;
            }
            Object value = readProp(key, entry.getValue(), keyPath, issues);
            if (value != null) {
                values.put(key, value);
            }
        }
        return StyleDoc.of(values);
    }

    private Object readProp(String key, JsonElement element, String path, List<LayoutIssue> issues) {
        return switch (key) {
            case "width", "height" -> readSize(element, path, issues);
            case "padding", "margin" -> readInsets(element, path, issues);
            case "minWidth", "maxWidth", "minHeight", "maxHeight", "gap",
                 "fontSize", "subFontSize", "lineSpacing" -> readLength(element, path, issues);
            case "grow", "shrink", "aspectRatio" -> readNumber(element, key, issues);
            case "visible", "marquee" -> readBoolean(element, path, issues);
            case "alignItems" -> readEnum(element, AlignItems.class, path, issues);
            case "justifyContent" -> readEnum(element, JustifyContent.class, path, issues);
            case "alignSelf" -> readEnum(element, AlignSelf.class, path, issues);
            case "radius" -> readRadius(element, path, issues);
            case "background" -> readBackground(element, path, issues);
            case "textAlign" -> readEnum(element, TextAlign.class, path, issues);
            case "textColor", "lyricsColor", "lyricsHighlightColor", "lyricsTranslationColor" ->
                    readColor(element, path, issues);
            case "template", "visibleWhen" -> element.isJsonPrimitive() ? element.getAsString() : null;
            default -> null;
        };
    }

    private SizeDoc readSize(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isString()) {
                String raw = primitive.getAsString();
                SizeSpec.Mode mode = StyleDoc.mode(raw);
                if (mode != null) {
                    return new SizeDoc(mode, null, null, null);
                }
                Length length = Length.parse(raw);
                if (length != null) {
                    return SizeDoc.fixed(length);
                }
                issues.add(LayoutIssue.error(path, "bad size '" + raw + "'"));
                return null;
            }
            return SizeDoc.fixed(Length.du(primitive.getAsFloat()));
        }
        if (!element.isJsonObject()) {
            issues.add(LayoutIssue.error(path, "size must be a number, string or object"));
            return null;
        }
        JsonObject json = element.getAsJsonObject();
        Length value = json.has("value") ? readLength(json.get("value"), path + ".value", issues) : null;
        SizeSpec.Mode mode = json.has("mode") ? StyleDoc.mode(json.get("mode").getAsString()) : null;
        if (mode == null) {
            mode = value != null ? SizeSpec.Mode.FIXED : SizeSpec.Mode.WRAP_CONTENT;
        }
        Length min = json.has("min") ? readLength(json.get("min"), path + ".min", issues) : null;
        Length max = json.has("max") ? readLength(json.get("max"), path + ".max", issues) : null;
        return new SizeDoc(mode, value, min, max);
    }

    private InsetsDoc readInsets(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            if (array.size() == 1) {
                return InsetsDoc.all(readLength(array.get(0), path + "[0]", issues));
            }
            if (array.size() == 2) {
                Length horizontal = readLength(array.get(0), path + "[0]", issues);
                Length vertical = readLength(array.get(1), path + "[1]", issues);
                return new InsetsDoc(horizontal, vertical, horizontal, vertical);
            }
            if (array.size() == 4) {
                return new InsetsDoc(
                        readLength(array.get(0), path + "[0]", issues),
                        readLength(array.get(1), path + "[1]", issues),
                        readLength(array.get(2), path + "[2]", issues),
                        readLength(array.get(3), path + "[3]", issues));
            }
            issues.add(LayoutIssue.error(path, "expected 1, 2 or 4 insets"));
            return null;
        }
        if (element.isJsonObject()) {
            JsonObject json = element.getAsJsonObject();
            Length left = json.has("left") ? readLength(json.get("left"), path + ".left", issues) : Length.ZERO;
            Length top = json.has("top") ? readLength(json.get("top"), path + ".top", issues) : Length.ZERO;
            Length right = json.has("right") ? readLength(json.get("right"), path + ".right", issues) : Length.ZERO;
            Length bottom = json.has("bottom") ? readLength(json.get("bottom"), path + ".bottom", issues) : Length.ZERO;
            return new InsetsDoc(left, top, right, bottom);
        }
        return InsetsDoc.all(readLength(element, path, issues));
    }

    private Length readLength(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            return Length.du(element.getAsFloat());
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            Length length = Length.parse(element.getAsString());
            if (length != null) {
                return length;
            }
        }
        issues.add(LayoutIssue.error(path, "bad length " + element));
        return null;
    }

    private Float readNumber(JsonElement element, String key, List<LayoutIssue> issues) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            return element.getAsFloat();
        }
        issues.add(LayoutIssue.error(key, "expected a number"));
        return null;
    }

    private Boolean readBoolean(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
            return element.getAsBoolean();
        }
        issues.add(LayoutIssue.error(path, "expected a boolean"));
        return null;
    }

    private <E extends Enum<E>> E readEnum(JsonElement element, Class<E> type, String path,
                                           List<LayoutIssue> issues) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            issues.add(LayoutIssue.error(path, "expected a string"));
            return null;
        }
        String raw = element.getAsString();
        for (E constant : type.getEnumConstants()) {
            if (camel(constant.name()).equalsIgnoreCase(raw) || constant.name().equalsIgnoreCase(raw)) {
                return constant;
            }
        }
        issues.add(LayoutIssue.warning(path, "unknown value '" + raw + "'"));
        return null;
    }

    private RadiusDoc readRadius(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element.isJsonPrimitive() && "auto".equalsIgnoreCase(element.getAsString().trim())) {
            return RadiusDoc.AUTO;
        }
        JsonArray array = element.isJsonArray() ? element.getAsJsonArray() : null;
        int count = array == null ? 1 : array.size();
        if (count != 1 && count != 4) {
            issues.add(LayoutIssue.error(path, "expected 1 or 4 radii"));
            return null;
        }
        RadiusDoc.Value[] values = new RadiusDoc.Value[count];
        for (int index = 0; index < count; index++) {
            JsonElement entry = array == null ? element : array.get(index);
            values[index] = entry.isJsonPrimitive() ? RadiusDoc.Value.parse(entry.getAsString()) : null;
            if (values[index] == null) {
                String location = array == null ? path : path + "[" + index + "]";
                issues.add(LayoutIssue.error(location, "expected a non-negative radius in design units or percent"));
                return null;
            }
        }
        return count == 1 ? RadiusDoc.of(values[0], values[0], values[0], values[0])
                : RadiusDoc.of(values[0], values[1], values[2], values[3]);
    }

    private ColorDoc readColor(JsonElement element, String path, List<LayoutIssue> issues) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String raw = element.getAsString();
            ColorDoc color = ColorDoc.parse(raw);
            if (color != null) {
                return color;
            }
            ColorDoc legacy = legacyTextColor(raw);
            if (legacy != null) {
                return legacy;
            }
        }
        issues.add(LayoutIssue.error(path, "expected #AARRGGBB"));
        return null;
    }

    /** The first text-color iteration used these enum names; map them for existing layouts. */
    private static ColorDoc legacyTextColor(String raw) {
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "emphasize" -> new ColorDoc(0xFFFFFFFF);
            case "normal" -> new ColorDoc(0xE0FFFFFF);
            case "fade" -> new ColorDoc(0x55FFFFFF);
            default -> null;
        };
    }

    private BackgroundDoc readBackground(JsonElement element, String path, List<LayoutIssue> issues) {
        if (!element.isJsonObject()) {
            issues.add(LayoutIssue.error(path, "background must be an object"));
            return null;
        }
        JsonObject json = element.getAsJsonObject();
        float mix = json.has("mix") ? json.get("mix").getAsFloat() : -1f;
        float vividnessMix = json.has("vividnessMix") ? json.get("vividnessMix").getAsFloat() : -1f;
        float blackOverlay = json.has("blackOverlay") ? json.get("blackOverlay").getAsFloat() : -1f;
        float darken = json.has("darken") ? json.get("darken").getAsFloat() : -1f;
        float blur = json.has("blur") ? json.get("blur").getAsFloat() : -1f;
        return new BackgroundDoc(mix, vividnessMix, blackOverlay, darken, blur);
    }

    private static JsonObject writeBackground(BackgroundDoc background) {
        JsonObject json = new JsonObject();
        if (background.mix() >= 0) {
            json.add("mix", number(background.mix()));
        }
        if (background.vividnessMix() >= 0) {
            json.add("vividnessMix", number(background.vividnessMix()));
        }
        if (background.blackOverlay() >= 0) {
            json.add("blackOverlay", number(background.blackOverlay()));
        }
        if (background.darken() >= 0) {
            json.add("darken", number(background.darken()));
        }
        if (background.blur() >= 0) {
            json.add("blur", number(background.blur()));
        }
        return json;
    }

    /** Radius is always a design unit, so {@code px} is rejected instead of silently scaled. */
    private static boolean isStructural(String key) {
        for (String structural : STRUCTURAL_KEYS) {
            if (structural.equals(key)) {
                return true;
            }
        }
        return false;
    }

    private JsonObject writeBox(NodeDoc.BoxDoc box) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "box");
        json.addProperty("id", box.id());
        json.addProperty("direction", box.direction() == FlexDirection.ROW ? "row" : "column");
        for (Map.Entry<String, Object> entry : box.style().values().entrySet()) {
            json.add(entry.getKey(), writeValue(entry.getKey(), entry.getValue()));
        }
        JsonArray children = new JsonArray();
        for (NodeDoc child : box.children()) {
            children.add(child instanceof NodeDoc.BoxDoc nested ? writeBox(nested) : writeLeaf((NodeDoc.LeafDoc) child));
        }
        json.add("children", children);
        return json;
    }

    private JsonObject writeLeaf(NodeDoc.LeafDoc leaf) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "leaf");
        json.addProperty("id", leaf.id());
        for (Map.Entry<String, Object> entry : leaf.style().values().entrySet()) {
            json.add(entry.getKey(), writeValue(entry.getKey(), entry.getValue()));
        }
        return json;
    }

    private JsonElement writeValue(String key, Object value) {
        return switch (value) {
            case Length length -> writeLength(length);
            case InsetsDoc insets -> {
                JsonArray array = new JsonArray();
                array.add(writeLength(insets.left()));
                array.add(writeLength(insets.top()));
                array.add(writeLength(insets.right()));
                array.add(writeLength(insets.bottom()));
                yield array;
            }
            case SizeDoc size -> writeSize(size);
            case RadiusDoc radius -> writeRadius(radius);
            case BackgroundDoc background -> writeBackground(background);
            case ColorDoc color -> new JsonPrimitive(color.format());
            case Enum<?> constant -> new JsonPrimitive(camel(constant.name()));
            case Boolean flag -> new JsonPrimitive(flag);
            case Number number -> number(number.floatValue());
            case String text -> new JsonPrimitive(text);
            default -> null;
        };
    }

    private JsonElement writeSize(SizeDoc size) {
        JsonObject json = new JsonObject();
        json.addProperty("mode", switch (size.mode()) {
            case FIXED -> "fixed";
            case WRAP_CONTENT -> "wrap";
            case MATCH_PARENT -> "match";
        });
        if (size.value() != null) {
            json.add("value", writeLength(size.value()));
        }
        if (size.min() != null) {
            json.add("min", writeLength(size.min()));
        }
        if (size.max() != null) {
            json.add("max", writeLength(size.max()));
        }
        return json;
    }

    private JsonElement writeRadius(RadiusDoc radius) {
        if (radius instanceof RadiusDoc.Auto) {
            return new JsonPrimitive("auto");
        }
        if (radius instanceof RadiusDoc.Percent percent) {
            return new JsonPrimitive(trim(percent.percent()) + "%");
        }
        JsonArray array = new JsonArray();
        for (RadiusDoc.Value value : radius.values()) {
            array.add(value.percent() ? new JsonPrimitive(trim(value.amount()) + "%") : number(value.amount()));
        }
        return array;
    }

    private JsonElement writeLength(Length length) {
        if (length.unit() == Length.Unit.PX) {
            return new JsonPrimitive(trim(length.value()) + "px");
        }
        return number(length.value());
    }

    private static JsonElement number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return new JsonPrimitive((int) value);
        }
        return new JsonPrimitive(value);
    }

    private static String trim(float value) {
        return value == Math.rint(value) ? Integer.toString((int) value) : Float.toString(value);
    }

    static String camel(String name) {
        StringBuilder builder = new StringBuilder(name.length());
        boolean upper = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_') {
                upper = true;
                continue;
            }
            builder.append(upper ? Character.toUpperCase(c) : Character.toLowerCase(c));
            upper = false;
        }
        return builder.toString();
    }
}
