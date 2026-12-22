package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.*;
import java.util.*;

/** Immutable editing snapshot. Keep absent fields intact until after inheritance is resolved. */
public final class PresetDraft {
    private static final HudLayoutJsonCodec CODEC = new HudLayoutJsonCodec();
    private static final Set<String> STRUCTURE = Set.of("id", "type", "kind", "name", "children");
    private final JsonObject raw;
    private final JsonObject base;
    private final JsonObject effective;
    private final Map<String, JsonObject> localNodes;
    private final Map<String, JsonObject> inheritedNodes;
    private final Map<String, JsonObject> nodes;
    private final HudLayoutJsonCodec.LoadResult result;
    private final Set<String> missingNodes;

    public record Key(String node, String key) {
        public Key {
            if ("scale".equals(key)) node = "";
        }

        public static Key of(JsonObject entry) {
            return new Key(entry.has("node") && !entry.get("node").isJsonNull()
                    ? entry.get("node").getAsString() : "", entry.get("key").getAsString());
        }

        JsonObject entry() {
            JsonObject out = new JsonObject();
            if (!node.isEmpty()) out.addProperty("node", node);
            out.addProperty("key", key);
            return out;
        }
    }

    PresetDraft(JsonObject raw, PresetDraft parent) {
        this(raw, parent == null ? new JsonObject() : parent.effective);
    }

    private PresetDraft(JsonObject raw, JsonObject base) {
        this.raw = raw;
        this.base = base;
        localNodes = child() ? overrides(raw) : index(raw);
        inheritedNodes = index(base);
        JsonObject merged = raw.deepCopy();
        List<LayoutIssue> warnings = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>();
        if (child()) {
            if (raw.has("root")) throw new IllegalArgumentException("child must use overrides instead of root");
            JsonObject root = base.getAsJsonObject("root").deepCopy();
            merged.add("root", root);
            if (!raw.has("scale")) merged.add("scale", base.get("scale"));
            Map<String, JsonObject> targets = index(merged);
            localNodes.forEach((id, source) -> {
                JsonObject target = targets.get(id);
                if (target == null) {
                    missing.add(id);
                    return;
                }
                for (String key : source.keySet()) {
                    if (STRUCTURE.contains(key)) throw new IllegalArgumentException("cannot override " + key);
                    JsonElement value = source.get(key);
                    if (key.equals("background") && value.isJsonObject() && target.has(key)) {
                        JsonObject bg = target.getAsJsonObject(key);
                        value.getAsJsonObject().entrySet().forEach(e -> put(bg, e.getKey(), e.getValue()));
                    } else put(target, key, value);
                }
            });
        }
        if (child()) {
            for (String field : List.of("quick", "quickOrder")) {
                if (!raw.has(field)) continue;
                for (var item : raw.getAsJsonArray(field)) {
                    String id = Key.of(item.getAsJsonObject()).node();
                    if (!id.isEmpty() && !inheritedNodes.containsKey(id)) missing.add(id);
                }
            }
        }
        missingNodes = Set.copyOf(missing);
        missing.forEach(id -> warnings.add(LayoutIssue.warning(id, "unmatched inherited node")));
        var decoded = CODEC.read(merged, raw.get("uuid").getAsString());
        warnings.addAll(decoded.issues());
        result = new HudLayoutJsonCodec.LoadResult(decoded.document(), warnings);
        effective = decoded.document() == null ? merged : CODEC.tree(decoded.document());
        nodes = index(effective);
        var entries = quickMap(base);
        applyQuick(entries, raw);
        entries.keySet().removeIf(key -> !key.node.isEmpty() && !nodes.containsKey(key.node));
        JsonArray quick = new JsonArray();
        if (child() && raw.has("quickOrder")) {
            for (JsonElement item : raw.getAsJsonArray("quickOrder")) {
                var entry = entries.remove(Key.of(item.getAsJsonObject()));
                if (entry != null) quick.add(entry);
            }
        }
        entries.values().forEach(quick::add);
        effective.add("quick", quick);
    }

    private static void put(JsonObject obj, String key, JsonElement value) {
        if (value == null || value.isJsonNull()) obj.remove(key);
        else obj.add(key, value);
    }

    private static Map<String, JsonObject> overrides(JsonObject doc) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (doc.has("overrides")) {
            doc.getAsJsonObject("overrides").entrySet().forEach(entry ->
                    out.put(entry.getKey(), entry.getValue().getAsJsonObject()));
        }
        return out;
    }

    private static Map<String, JsonObject> index(JsonObject doc) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (doc.has("root")) collect(doc.getAsJsonObject("root"), out);
        return out;
    }

    private static void collect(JsonObject node, Map<String, JsonObject> out) {
        String id = node.get("id").getAsString();
        if (out.put(id, node) != null) throw new IllegalArgumentException("duplicate id " + id);
        if (node.has("children")) {
            for (JsonElement child : node.getAsJsonArray("children")) collect(child.getAsJsonObject(), out);
        }
    }

    private static Map<Key, JsonObject> quickMap(JsonObject doc) {
        Map<Key, JsonObject> map = new LinkedHashMap<>();
        applyQuick(map, doc);
        return map;
    }

    private static void applyQuick(Map<Key, JsonObject> map, JsonObject doc) {
        if (!doc.has("quick")) return;
        for (JsonElement e : doc.getAsJsonArray("quick")) {
            JsonObject item = e.getAsJsonObject();
            Key key = Key.of(item);
            if (item.has("pin") && !item.get("pin").getAsBoolean()) map.remove(key);
            else map.put(key, item);
        }
    }

    public boolean unmatchedReferences() { return !missingNodes.isEmpty(); }

    public PresetDraft cleanMissingSettings() {
        if (missingNodes.isEmpty()) return this;
        JsonObject next = raw.deepCopy();
        if (next.has("overrides")) next.getAsJsonObject("overrides").keySet().removeAll(missingNodes);
        for (String field : List.of("quick", "quickOrder")) {
            if (!next.has(field)) continue;
            JsonArray items = next.getAsJsonArray(field);
            items.asList().removeIf(item -> missingNodes.contains(Key.of(item.getAsJsonObject()).node()));
            if (items.isEmpty()) next.remove(field);
        }
        return new PresetDraft(next, base);
    }

    public boolean child() { return raw.has("parent"); }
    public String uuid() { return raw.get("uuid").getAsString(); }
    public HudLayoutJsonCodec.LoadResult result() { return result; }
    public HudLayoutDocument document() { return result.document(); }
    JsonObject raw() { return raw; }
    public JsonArray quick() { return effective.getAsJsonArray("quick").deepCopy(); }
    public boolean pinned(Key key) { return quickMap(effective).containsKey(key); }
    public boolean inheritedPin(Key key) { return pinned(key) && !quickMap(raw).containsKey(key); }
    public boolean hasParentValue(Key key) {
        return get(key.node.isEmpty() ? base : inheritedNodes.get(key.node), key.key) != null;
    }

    /** Order is independent of pin overrides, so inherited labels and controls stay live. */
    private static void writeOrder(JsonObject out, JsonObject parent, List<Key> order) {
        out.remove("quickOrder");
        var natural = quickMap(parent);
        applyQuick(natural, out);
        if (order.equals(List.copyOf(natural.keySet()))) return;
        JsonArray keys = new JsonArray();
        order.forEach(key -> keys.add(key.entry()));
        out.add("quickOrder", keys);
    }

    public PresetDraft moveQuick(int from, int to) {
        var entries = quickMap(effective);
        if (from == to || from < 0 || to < 0 || from >= entries.size() || to >= entries.size()) return this;
        var order = new ArrayList<>(entries.keySet());
        order.add(to, order.remove(from));
        var next = raw.deepCopy();
        if (child()) {
            writeOrder(next, base, order);
        } else {
            JsonArray list = new JsonArray();
            order.forEach(key -> list.add(entries.get(key).deepCopy()));
            next.add("quick", list);
        }
        return new PresetDraft(next, base);
    }

    public PresetDraft toggle(Key key) {
        JsonObject next = raw.deepCopy();
        JsonArray list = new JsonArray();
        if (raw.has("quick")) for (JsonElement item : raw.getAsJsonArray("quick")) {
            if (!key.equals(Key.of(item.getAsJsonObject()))) list.add(item);
        }
        boolean parentPin = quickMap(base).containsKey(key);
        if (pinned(key) && parentPin) {
            JsonObject off = key.entry();
            off.addProperty("pin", false);
            list.add(off);
        } else if (!pinned(key) && !parentPin) list.add(key.entry());
        next.add("quick", list);
        if (child() && raw.has("quickOrder")) {
            var order = new ArrayList<>(quickMap(effective).keySet());
            if (!order.remove(key)) order.add(key);
            writeOrder(next, base, order);
        }
        return new PresetDraft(next, base);
    }

    private static JsonElement get(JsonObject node, String key) {
        if (node == null) return null;
        if (!key.startsWith("background.")) return node.get(key);
        return node.has("background") && node.get("background").isJsonObject()
                ? node.getAsJsonObject("background").get(key.substring(11)) : null;
    }

    public JsonElement value(Key key) {
        return get(key.node.isEmpty() ? effective : nodes.get(key.node), key.key);
    }

    public boolean inherited(Key key) {
        return child() && get(key.node.isEmpty() ? raw : localNodes.get(key.node), key.key) == null;
    }

    private static boolean defaultChoice(String key, JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) return false;
        return switch (key) {
            case "visible", "marquee" -> value.getAsBoolean();
            case "alignSelf", "radius" -> value.getAsString().equals("auto");
            case "alignItems", "justifyContent" -> value.getAsString().equals("start");
            case "textAlign" -> value.getAsString().equals("left");
            default -> false;
        };
    }

    public boolean hasFixedRootAxis() {
        StyleDoc style = document().root().style();
        return style.width().isFixed() || style.height().isFixed();
    }

    /** GUI deltas relative to the immutable draft captured at pointer down. */
    public PresetDraft resizeRoot(float dw, float dh) {
        StyleDoc style = document().root().style();
        PresetDraft next = resizeAxis("width", style.width(), dw);
        return next.resizeAxis("height", style.height(), dh);
    }

    private PresetDraft resizeAxis(String axis, SizeDoc size, float delta) {
        if (!size.isFixed() || delta == 0) return this;
        Length start = size.value();
        float factor = start.unit() == Length.Unit.DU ? document().scale() : 1f;
        float value = Math.max(1f, start.toPx(document().scale()) + delta) / factor;
        var resized = SizeDoc.fixed(new Length(value, start.unit()));
        return set(new Key(document().root().id(), axis), CODEC.writeValue(resized), false);
    }

    public PresetDraft set(Key key, JsonElement value, boolean explicit) {
        JsonObject next = raw.deepCopy();
        JsonObject target = next;
        JsonObject parent = base;
        if (!key.node.isEmpty()) {
            if (!nodes.containsKey(key.node)) throw new IllegalArgumentException("unknown node " + key.node);
            if (STRUCTURE.contains(key.key)) throw new IllegalArgumentException("cannot edit " + key.key);
            parent = inheritedNodes.get(key.node);
            if (child()) {
                if (!next.has("overrides")) next.add("overrides", new JsonObject());
                var patches = next.getAsJsonObject("overrides");
                if (!patches.has(key.node)) patches.add(key.node, new JsonObject());
                target = patches.getAsJsonObject(key.node);
            } else {
                target = index(next).get(key.node);
            }
        }
        JsonObject owner = target;
        String name = key.key;
        JsonElement inherited = get(parent, name);
        if (!explicit && (Objects.equals(value, inherited) ||
                inherited == null && defaultChoice(name, value))) value = null;
        if (name.startsWith("background.")) {
            if (value == null && (!target.has("background") || !target.get("background").isJsonObject())) return this;
            if (!target.has("background") || !target.get("background").isJsonObject())
                target.add("background", new JsonObject());
            target = target.getAsJsonObject("background");
            name = name.substring(11);
        }
        if (value == null) target.remove(name);
        else target.add(name, value);
        if (key.key.startsWith("background.") && target.isEmpty() && parent != null && parent.has("background"))
            owner.remove("background");
        if (child() && !key.node.isEmpty() && owner.isEmpty())
            next.getAsJsonObject("overrides").remove(key.node);
        return new PresetDraft(next, base);
    }

    public boolean matches(HudLayoutDocument doc) {
        return !child() || sameStructure(CODEC.tree(doc).getAsJsonObject("root"), base.getAsJsonObject("root"));
    }

    /** Keep explicit equal values, null masks and unresolved overrides across unrelated edits. */
    public PresetDraft withDocument(HudLayoutDocument doc) {
        JsonObject next = raw.deepCopy();
        JsonObject full = CODEC.tree(doc);
        next.add("scale", full.get("scale"));
        next.remove("unused");
        if (!child()) {
            next.add("root", full.get("root"));
        } else {
            if (!sameStructure(full.getAsJsonObject("root"), base.getAsJsonObject("root")))
                throw new IllegalArgumentException("child structure changed");
            if (full.get("scale").equals(base.get("scale")) && !full.get("scale").equals(raw.get("scale"))) next.remove("scale");
            JsonObject patches = next.has("overrides") ? next.getAsJsonObject("overrides") : new JsonObject();
            // The index owns the freshly encoded nodes. Strip the tree links after indexing.
            index(full).forEach((id, patch) -> {
                patch.keySet().removeAll(STRUCTURE);
                sparse(patch, inheritedNodes.get(id), localNodes.get(id));
                if (patch.isEmpty()) patches.remove(id);
                else patches.add(id, patch);
            });
            next.add("overrides", patches);
        }
        return new PresetDraft(next, base);
    }

    private static void sparse(JsonObject node, JsonObject parent, JsonObject local) {
        node.keySet().removeIf(key -> !parent.has(key) && defaultChoice(key, node.get(key)));
        for (String key : parent.keySet()) {
            if (STRUCTURE.contains(key)) continue;
            JsonElement original = local == null ? null : local.get(key);
            JsonElement value = node.get(key);
            if (value == null) node.add(key, JsonNull.INSTANCE);
            else if (key.equals("background")) {
                JsonObject bg = value.getAsJsonObject();
                sparse(bg, parent.getAsJsonObject(key), original != null && original.isJsonObject()
                        ? original.getAsJsonObject() : null);
                if (bg.isEmpty()) node.remove(key);
            } else if (value.equals(parent.get(key)) && !value.equals(original)) node.remove(key);
        }
    }

    static boolean sameStructure(JsonObject a, JsonObject b) {
        if (!a.get("id").equals(b.get("id")) || !a.get("type").equals(b.get("type"))) return false;
        if (!Objects.equals(a.get("kind"), b.get("kind")) || !Objects.equals(a.get("name"), b.get("name"))) return false;
        JsonArray left = a.getAsJsonArray("children"), right = b.getAsJsonArray("children");
        if (left == null || right == null) return left == right;
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++)
            if (!sameStructure(left.get(i).getAsJsonObject(), right.get(i).getAsJsonObject())) return false;
        return true;
    }

    /** Freeze the effective layout and ordered quick controls without changing the saved preset. */
    public PresetDraft detached() {
        if (!child()) return this;
        JsonObject independent = snapshot(uuid(), raw.get("name").getAsString(), null, false);
        return new PresetDraft(independent, (PresetDraft) null);
    }

    JsonObject snapshot(String uuid, String name, PresetDraft parent, boolean keepValues) {
        JsonObject out = effective.deepCopy();
        out.addProperty("uuid", uuid);
        out.addProperty("name", name);
        if (parent == null) return out;
        out.addProperty("parent", parent.uuid());
        out.remove("quick");
        out.remove("scale");
        out.remove("root");
        out.add("overrides", new JsonObject());
        if (!keepValues) return out;
        JsonArray quick = new JsonArray();
        var desired = quickMap(effective);
        var inherited = quickMap(parent.effective);
        for (Key key : inherited.keySet()) {
            if (desired.containsKey(key)) continue;
            JsonObject off = key.entry();
            off.addProperty("pin", false);
            quick.add(off);
        }
        desired.forEach((key, item) -> {
            if (!item.equals(inherited.get(key))) quick.add(item);
        });
        out.add("quick", quick);
        writeOrder(out, parent.effective, List.copyOf(desired.keySet()));
        return new PresetDraft(out, parent).withDocument(document()).raw;
    }
}
