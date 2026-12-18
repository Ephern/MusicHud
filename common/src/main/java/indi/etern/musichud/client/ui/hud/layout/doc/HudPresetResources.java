package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Raw resource documents, in deterministic order. Only the repository merges local overrides. */
public final class HudPresetResources {
    static final String DEFAULT_PATH = "hud/layout/" + HudPresetRepository.DEFAULT_ID + ".json";
    private static final System.Logger LOG = System.getLogger(HudPresetResources.class.getName());
    private static final JsonObject ORIGINAL = original();
    static final String DEFAULT_UUID = ORIGINAL.get("uuid").getAsString();
    private static final HudPresetResources INITIAL = new HudPresetResources(Map.of());
    private static volatile HudPresetResources current = INITIAL;

    record Source(String path, String pack, JsonObject json) {
        @Override @NotNull
        public String toString() { return path + " (" + pack + ")"; }
    }

    final Map<String, Source> sources;

    static HudPresetResources current() { return current; }
    boolean readyForUse() { return this != INITIAL; }

    // Serialize publication with the repository's last dependency check and local write.
    static synchronized void publish(HudPresetResources next) { current = next; }

    private static JsonObject original() {
        try (var stream = HudPresetResources.class.getResourceAsStream("/assets/music_hud/" + DEFAULT_PATH)) {
            var raw = JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(stream),
                    StandardCharsets.UTF_8)).getAsJsonObject();
            raw.remove("override");
            if (raw.has("parent") || raw.get("name").getAsString().isBlank())
                throw new IllegalStateException("Invalid bundled default preset " + DEFAULT_PATH);
            normalize(raw, "uuid");
            return raw;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static String normalize(JsonObject json, String key) {
        String text = json.get(key).getAsString();
        String uuid = UUID.fromString(text).toString();
        if (!uuid.equalsIgnoreCase(text)) throw new IllegalArgumentException("Invalid " + key + ": " + text);
        json.addProperty(key, uuid);
        return uuid;
    }

    HudPresetResources(Map<String, Source> files) {
        var result = new LinkedHashMap<String, Source>();
        result.put(DEFAULT_UUID, new Source(DEFAULT_PATH, "music_hud", ORIGINAL));
        for (var source : new TreeMap<>(files).values()) {
            try {
                JsonObject raw = source.json.deepCopy();
                raw.remove("override");
                String id = normalize(raw, "uuid");
                boolean root = DEFAULT_PATH.equals(source.path);
                if (root != DEFAULT_UUID.equals(id) || root && raw.has("parent"))
                    throw new IllegalArgumentException("Reserved default identity");
                if (raw.has("parent")) normalize(raw, "parent");
                if (root && !raw.has("name")) raw.add("name", ORIGINAL.get("name"));
                if (raw.get("name").getAsString().isBlank()) throw new IllegalArgumentException("Missing name");
                if (root) {
                    var checked = new PresetDraft(raw, null).result();
                    if (!checked.ok()) throw new IllegalArgumentException(checked.firstError());
                }
                var entry = new Source(source.path, source.pack, raw);
                if (root) result.put(id, entry);
                else {
                    var first = result.putIfAbsent(id, entry);
                    if (first != null) LOG.log(System.Logger.Level.WARNING,
                            "Duplicate HUD UUID " + id + " in " + entry + ", keeping " + first);
                }
            } catch (RuntimeException ex) {
                LOG.log(System.Logger.Level.WARNING, "Invalid HUD resource " + source, ex);
            }
        }
        sources = Collections.unmodifiableMap(result);
    }
}
