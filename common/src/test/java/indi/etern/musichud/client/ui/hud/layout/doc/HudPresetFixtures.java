package indi.etern.musichud.client.ui.hud.layout.doc;

import java.nio.file.Path;
import java.util.Map;

public final class HudPresetFixtures {
    private HudPresetFixtures() {}

    public static HudPresetRepository withBuiltinChild(Path directory, String id) {
        var root = com.google.gson.JsonParser.parseString("""
                {"version":1,"uuid":"%s","name":"Parent","scale":1,
                 "root":{"type":"box","id":"root","direction":"row","children":[]}}
                """.formatted(HudPresetResources.DEFAULT_UUID)).getAsJsonObject();
        var child = root.deepCopy();
        child.addProperty("uuid", id);
        child.addProperty("parent", HudPresetResources.DEFAULT_UUID);
        child.remove("root");
        child.add("overrides", new com.google.gson.JsonObject());
        child.addProperty("name", "Child");
        var parentSource = new HudPresetResources.Source(HudPresetResources.DEFAULT_PATH, "builtin", root);
        var childSource = new HudPresetResources.Source("hud/layout/child.json", "builtin", child);
        return new HudPresetRepository(directory, new HudPresetResources(Map.of(
                parentSource.path(), parentSource, childSource.path(), childSource)), false);
    }

    public static NodeDoc findByName(NodeDoc node, String name) {
        if (node.name().equals(name)) return node;
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                NodeDoc found = findByName(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    public static HudPresetRepository open(Path directory) {
        return new HudPresetRepository(directory, new HudPresetResources(Map.of()), false);
    }
}
