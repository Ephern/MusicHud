package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.*;
import indi.etern.musichud.utils.ClientDataFileStore;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** One directory scan per browsing/editing session. All file names originate here, never from parent references. */
public final class HudPresetRepository {
    /** Bundled root preset, relative to hud/layout/ without the .json extension. */
    public static final String DEFAULT_ID = "horizontal";
    static final String DEFAULT_ALIAS = "default";
    private static final String LEGACY_UUID = "a0000000-0000-4000-8000-000000000001";
    private static final Path DIR = Path.of("music-hud", "layout");
    private static final System.Logger LOG = System.getLogger(HudPresetRepository.class.getName());
    private final Path dir;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Set<String> conflicts = new HashSet<>();
    private final Map<String, PresetDraft> resolved = new HashMap<>();
    private final HudPresetResources resources;
    private final Set<String> shadows = new HashSet<>();
    private final Set<String> brokenShadows = new HashSet<>();
    private final boolean live;

    private record Entry(Path path, JsonObject json) {}
    public record Info(String uuid, String name, String parent, boolean builtin, boolean shadow) {}
    public enum Creation { CHILD, COPY, EMPTY }

    public HudPresetRepository() { this(DIR, HudPresetResources.current(), true); }

    HudPresetRepository(Path dir, JsonObject builtin) {
        this(dir, new HudPresetResources(Map.of(HudPresetResources.DEFAULT_PATH,
                new HudPresetResources.Source(HudPresetResources.DEFAULT_PATH, "builtin", builtin))), false);
    }

    HudPresetRepository(Path dir, HudPresetResources resources, boolean live) {
        this.dir = dir;
        this.resources = resources;
        this.live = live;
        if (!ready()) {
            // Early scene construction must not migrate files against a temporary default.
            String id = HudPresetResources.DEFAULT_UUID;
            entries.put(id, new Entry(overridePath(id), resources.sources.get(id).json()));
        } else reload();
    }

    public Path ensureDirectory() throws IOException {
        return Files.createDirectories(dir.toAbsolutePath().normalize());
    }

    public boolean ready() { return !live || resources.readyForUse(); }

    private Path overridePath(String id) {
        return dir.resolve("overrides").resolve(id + ".json");
    }

    private void reload() {
        entries.clear();
        resolved.clear();
        conflicts.clear();
        shadows.clear();
        brokenShadows.clear();
        resources.sources.forEach((id, source) -> {
            Path path = overridePath(id);
            JsonObject base = source.json();
            entries.put(id, new Entry(path, base));
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
            shadows.add(id);
            try {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not a regular file");
                JsonObject raw = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if (raw.has("parent")) HudPresetResources.normalize(raw, "parent");
                if (!id.equals(HudPresetResources.normalize(raw, "uuid"))
                        || !Objects.equals(base.get("parent"), raw.get("parent")))
                    throw new IllegalArgumentException("Incompatible override");
                raw.add("name", base.get("name"));
                entries.put(id, new Entry(path, raw));
            } catch (RuntimeException | IOException ex) {
                brokenShadows.add(id);
                LOG.log(System.Logger.Level.WARNING, "Ignoring HUD override " + path, ex);
            }
        });
        // Resolve against final parents. A resource must never depend on a local user file.
        for (var source : resources.sources.entrySet()) {
            try {
                resolve(source.getKey());
            } catch (RuntimeException ex) {
                LOG.log(System.Logger.Level.WARNING, "Invalid HUD chain " + source.getValue(), ex);
            }
        }
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.list(dir)) {
            for (Path path : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    JsonObject raw = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                    boolean legacy = !raw.has("uuid");
                    if (legacy) {
                        // The retired default is a local layout, never an override of the new default.
                        raw.addProperty("uuid", path.equals(dir.resolve("default.json"))
                                ? LEGACY_UUID : UUID.randomUUID().toString());
                        // Pre-UUID configs may still refer to this file after a display-name edit.
                        String file = path.getFileName().toString();
                        raw.addProperty("legacyFilename", file.substring(0, file.length() - ".json".length()));
                        var builtin = resources.sources.get(HudPresetResources.DEFAULT_UUID).json();
                        if (!raw.has("quick") && !raw.has("parent") && builtin.has("quick"))
                            raw.add("quick", builtin.get("quick"));
                    }
                    String uuid = HudPresetResources.normalize(raw, "uuid");
                    if (entries.containsKey(uuid)) {
                        var source = resources.sources.get(uuid);
                        if (source != null && source.json().equals(raw)) continue;
                        if (source == null) conflicts.add(uuid);
                        throw new IllegalArgumentException("duplicate UUID " + uuid);
                    }
                    if (!raw.has("name")) raw.addProperty("name", path.getFileName().toString().replaceFirst("[.]json$", ""));
                    raw.get("name").getAsString();
                    if (raw.has("parent")) HudPresetResources.normalize(raw, "parent");
                    if (legacy && !new HudLayoutJsonCodec().read(raw, path.toString()).ok())
                        throw new IllegalArgumentException("invalid legacy layout");
                    if (legacy && !write(path, raw)) throw new IOException("UUID migration failed");
                    entries.put(uuid, new Entry(path, raw));
                } catch (RuntimeException | IOException ex) {
                    LOG.log(System.Logger.Level.WARNING, "Invalid preset " + path, ex);
                }
            }
        } catch (IOException ex) {
            LOG.log(System.Logger.Level.WARNING, "Cannot list " + dir, ex);
            return;
        }
        migrateUuidFilenames();
    }

    private void migrateUuidFilenames() {
        // Wait for all parents and duplicate identities to be known. Preserve hand-named files.
        for (var item : entries.entrySet()) {
            String id = item.getKey();
            Entry entry = item.getValue();
            if (resources.sources.containsKey(id) || conflicts.contains(id)
                    || !entry.path.getFileName().toString().equalsIgnoreCase(id + ".json")) continue;
            String name = entry.json.get("name").getAsString();
            if (name.isBlank() || name.equalsIgnoreCase(id)) continue;
            try {
                resolve(id);
                Path target = HudPresetNames.available(dir, name, entry.path);
                Files.move(entry.path, target);
                item.setValue(new Entry(target, entry.json));
            } catch (IOException | RuntimeException ex) {
                LOG.log(System.Logger.Level.WARNING, "Keeping HUD preset at " + entry.path, ex);
            }
        }
    }

    private static boolean write(Path path, JsonObject json) {
        return ClientDataFileStore.writeString(path, HudLayoutJsonCodec.stringify(json));
    }

    public Info info(String id) {
        if (id == null || id.isBlank() || DEFAULT_ALIAS.equals(id) || DEFAULT_ID.equals(id))
            id = HudPresetResources.DEFAULT_UUID;
        if (!entries.containsKey(id)) {
            for (var e : entries.entrySet())
                if (e.getValue().path.getFileName().toString().equals(id + ".json")) return info(e.getKey());
            for (var e : entries.entrySet()) {
                JsonElement alias = e.getValue().json.get("legacyFilename");
                if (!resources.sources.containsKey(e.getKey()) && alias != null && alias.isJsonPrimitive()
                        && id.equals(alias.getAsString())) return info(e.getKey());
            }
            return null;
        }
        JsonObject raw = entries.get(id).json;
        return new Info(id, raw.get("name").getAsString(), raw.has("parent") ? raw.get("parent").getAsString() : null,
                resources.sources.containsKey(id), shadows.contains(id));
    }

    public List<Info> list() {
        List<Info> list = new ArrayList<>();
        appendChildren(list, null, new HashSet<>());
        return list;
    }

    private void appendChildren(List<Info> list, String parent, Set<String> seen) {
        Map<String, List<Info>> children = new HashMap<>();
        for (String uuid : entries.keySet()) {
            Info item = info(uuid);
            if (item == null) continue;
            if (item.builtin && item.parent != null && !resources.sources.containsKey(item.parent)) continue;
            children.computeIfAbsent(item.parent, ignored -> new ArrayList<>()).add(item);
        }
        // Even malformed files can form arbitrarily long chains. Do not recurse on the UI thread.
        Deque<Info> pending = new ArrayDeque<>(children.getOrDefault(parent, List.of()));
        while (!pending.isEmpty()) {
            Info item = pending.removeFirst();
            if (!seen.add(item.uuid)) continue;
            list.add(item);
            for (Info child : children.getOrDefault(item.uuid, List.of()).reversed()) pending.addFirst(child);
        }
    }

    public List<Info> descendants(String uuid) {
        List<Info> out = new ArrayList<>();
        appendChildren(out, uuid, new HashSet<>(Set.of(uuid)));
        return out;
    }

    public PresetDraft resolve(String id) {
        Info item = info(id);
        if (item == null) throw new IllegalArgumentException("Missing preset " + id);
        List<String> chain = new ArrayList<>();
        for (String uuid = item.uuid; uuid != null; uuid = Objects.requireNonNull(info(uuid)).parent) {
            if (!entries.containsKey(uuid) || conflicts.contains(uuid) || chain.contains(uuid) || chain.size() >= 16)
                throw new IllegalArgumentException("Invalid preset chain " + chain + " -> " + uuid);
            Info info = info(uuid);
            String parent = null;
            if (info != null) {
                parent = info.parent;
            }
            if (parent != null && resources.sources.containsKey(uuid) && !resources.sources.containsKey(parent))
                throw new IllegalArgumentException("Missing resource parent " + parent + " for " + uuid);
            chain.add(uuid);
        }
        PresetDraft parent = null;
        for (String uuid : chain.reversed()) {
            PresetDraft draft = resolved.get(uuid);
            if (draft == null) {
                Entry entry = entries.get(uuid);
                try {
                    draft = checked(entry.json, parent);
                } catch (RuntimeException ex) {
                    if (!shadows.contains(uuid) || !brokenShadows.add(uuid)) throw ex;
                    LOG.log(System.Logger.Level.WARNING, "Ignoring HUD override " + entry.path, ex);
                    var original = resources.sources.get(uuid).json();
                    entries.put(uuid, new Entry(entry.path, original));
                    draft = checked(original, parent);
                }
                resolved.put(uuid, draft);
            }
            parent = draft;
        }
        return parent;
    }

    private static PresetDraft checked(JsonObject json, PresetDraft parent) {
        var draft = new PresetDraft(json, parent);
        if (!draft.result().ok()) throw new IllegalArgumentException(draft.uuid() + ": " + draft.result().firstError());
        return draft;
    }

    public PresetDraft effective(String id) {
        try {
            return resolve(id);
        } catch (RuntimeException ex) {
            return resolve(DEFAULT_ID);
        }
    }

    public boolean writable(String uuid) {
        return ready() && entries.containsKey(uuid) && !brokenShadows.contains(uuid) && !conflicts.contains(uuid) && !stale(uuid);
    }

    /** Compare only the resource inputs of this draft, including indirect ancestors. */
    public boolean stale(String uuid) {
        return live && changed(uuid, HudPresetResources.current());
    }

    private boolean changed(String uuid, HudPresetResources latest) {
        if (resources == latest) return false;
        for (int depth = 0; uuid != null; depth++) {
            if (depth >= 16 || !entries.containsKey(uuid)) return true;
            var old = resources.sources.get(uuid);
            var next = latest.sources.get(uuid);
            if (old == null ? next != null : next == null || !old.json().equals(next.json())) return true;
            Info info = info(uuid);
            if (info != null) {
                uuid = info.parent;
            }
        }
        return false;
    }

    public HudLayoutJsonCodec.LoadResult load(String id) {
        // Config loading can precede the first resource reload. Only the bundled default
        // exists in this snapshot; HudScene retries the configured ID after publication.
        if (!ready()) return resolve(DEFAULT_ID).result();
        try {
            return resolve(id).result();
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "Using built-in HUD for " + id, ex);
            var fallback = resolve(DEFAULT_ID).result();
            return new HudLayoutJsonCodec.LoadResult(fallback.document(), List.of(LayoutIssue.warning("$", ex.toString())));
        }
    }

    public boolean save(String id, HudLayoutDocument document) {
        try {
            return save(resolve(id).withDocument(document));
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "Cannot save " + id, ex);
            return false;
        }
    }

    public boolean canSave(PresetDraft draft) {
        return canSaveCurrent(draft, draft.raw().get("parent"));
    }

    public boolean save(PresetDraft draft) {
        synchronized (HudPresetResources.class) {
            return saveCurrent(draft, draft.raw().get("parent"));
        }
    }

    /** Only an explicit detach may remove the parent recorded when editing began. */
    public boolean saveDetached(PresetDraft draft, String expectedParent) {
        synchronized (HudPresetResources.class) {
            if (expectedParent == null || draft.child() || resources.sources.containsKey(draft.uuid())) return false;
            return saveCurrent(draft, new JsonPrimitive(expectedParent));
        }
    }

    private boolean canSaveCurrent(PresetDraft draft, JsonElement expectedParent) {
        if (!draft.result().ok() || !writable(draft.uuid())) return false;
        Entry old = entries.get(draft.uuid());
        return old != null && Objects.equals(old.json.get("parent"), expectedParent);
    }

    private boolean saveCurrent(PresetDraft draft, JsonElement expectedParent) {
        if (!canSaveCurrent(draft, expectedParent)) return false;
        Entry old = entries.get(draft.uuid());
        JsonObject raw = draft.raw().deepCopy();
        raw.add("name", old.json.get("name"));
        if (raw.equals(old.json)) return true;
        if (!write(old.path, raw)) return false;
        if (resources.sources.containsKey(draft.uuid())) shadows.add(draft.uuid());
        entries.put(draft.uuid(), new Entry(old.path, raw));
        resolved.clear();
        resolved.put(draft.uuid(), draft);
        return true;
    }

    public boolean rename(String uuid, String name) {
        if (!writable(uuid) || Objects.requireNonNull(info(uuid)).builtin || name.isBlank()) return false;
        Entry old = entries.get(uuid);
        JsonObject raw = old.json.deepCopy();
        raw.addProperty("name", name.strip());
        Path target = HudPresetNames.available(dir, name, old.path);
        boolean moved = !old.path.equals(target);
        try {
            if (moved) Files.move(old.path, target);
            if (!write(target, raw)) {
                if (moved) Files.move(target, old.path);
                return false;
            }
        } catch (IOException ex) {
            LOG.log(System.Logger.Level.WARNING, "Cannot rename HUD preset " + old.path, ex);
            reload();
            return false;
        }
        entries.put(uuid, new Entry(target, raw));
        resolved.clear();
        return true;
    }

    public String create(String source, Creation mode, String name) {
        Info base = info(source);
        if (!ready() || base == null || stale(base.uuid)) return null;
        String uuid = UUID.randomUUID().toString();
        PresetDraft origin = resolve(source);
        if (mode == Creation.CHILD) {
            int depth = 0;
            for (Info i = info(source); i != null; i = i.parent == null ? null : info(i.parent))
                if (++depth >= 16) return null;
        }
        if (name.isBlank()) return null;
        String displayName = HudPresetNames.uniqueDisplayName(name,
                entries.values().stream().map(entry -> entry.json.get("name").getAsString()).toList());
        JsonObject raw = origin.snapshot(uuid, displayName, mode == Creation.CHILD ? origin : null, false);
        if (mode == Creation.EMPTY) {
            raw.add("root", JsonParser.parseString("{\"id\":\"root\",\"type\":\"box\",\"children\":[]}"));
            raw.addProperty("scale", 1);
            raw.add("quick", JsonParser.parseString("[{\"key\":\"scale\"}]"));
        }
        Path path = HudPresetNames.available(dir, displayName, null);
        if (!ClientDataFileStore.writeNewString(path, HudLayoutJsonCodec.stringify(raw))) return null;
        entries.put(uuid, new Entry(path, raw));
        return uuid;
    }

    public boolean reset(String uuid, boolean detach) {
        Info i = info(uuid);
        if (i == null || conflicts.contains(uuid) || stale(uuid)) return false;
        if (i.builtin) {
            if (detach || !i.shadow || !ClientDataFileStore.delete(entries.get(uuid).path)) return false;
        } else {
            if (i.parent == null) return false;
            PresetDraft parent = detach ? null : resolve(i.parent);
            JsonObject raw = (detach ? resolve(uuid) : parent).snapshot(uuid, i.name, parent, false);
            if (!write(entries.get(uuid).path, raw)) return false;
        }
        reload();
        return true;
    }

    public boolean delete(String uuid, boolean cascade) {
        Info item = info(uuid);
        if (item == null || item.builtin || !writable(uuid)) return false;
        Map<Path, JsonObject> changes = new LinkedHashMap<>();
        for (Info child : descendants(uuid).reversed()) {
            if (child.builtin || !writable(child.uuid)) return false;
            Path path = entries.get(child.uuid).path;
            if (cascade) changes.put(path, null);
            else if (uuid.equals(child.parent)) {
                PresetDraft parent = item.parent == null ? null : resolve(item.parent);
                changes.put(path, resolve(child.uuid).snapshot(child.uuid, child.name, parent, true));
            }
        }
        changes.put(entries.get(uuid).path, null);
        Map<Path, String> backup = new LinkedHashMap<>();
        try {
            for (var change : changes.entrySet()) {
                Path path = change.getKey();
                backup.put(path, Files.readString(path));
                if (!(change.getValue() == null ? ClientDataFileStore.delete(path) : write(path, change.getValue())))
                    throw new IOException("Failed to update " + path);
            }
            return true;
        } catch (IOException ex) {
            backup.forEach((path, text) -> {
                if (!ClientDataFileStore.writeString(path, text))
                    LOG.log(System.Logger.Level.ERROR, "Restore failed for " + path);
            });
            LOG.log(System.Logger.Level.ERROR, "Delete rolled back", ex);
            return false;
        } finally {
            reload();
        }
    }
}
