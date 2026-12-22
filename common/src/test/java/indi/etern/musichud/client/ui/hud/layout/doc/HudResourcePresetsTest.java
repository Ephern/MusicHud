package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.*;

import static indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository.Creation.CHILD;
import static indi.etern.musichud.client.ui.hud.layout.doc.HudPresetResources.*;
import static org.junit.jupiter.api.Assertions.*;

class HudResourcePresetsTest {
    @TempDir Path dir;
    private static final String PARENT = "00000000-0000-4000-8000-000000000002";
    private static final String CHILD_ID = "00000000-0000-4000-8000-000000000003";
    private static final PresetDraft.Key SCALE = new PresetDraft.Key("", "scale");

    private static Source source(String name, String id, String parent) {
        JsonObject raw = JsonParser.parseString("""
                {"version":1,"root":{"id":"root","type":"box","children":[]}}
                """).getAsJsonObject();
        raw.addProperty("name", name);
        raw.addProperty("uuid", id);
        if (parent != null) {
            raw.remove("root");
            raw.add("overrides", new JsonObject());
            raw.addProperty("parent", parent);
        }
        else raw.addProperty("scale", 2);
        return new Source("hud/layout/" + name + ".json", "pack", raw);
    }

    private static HudPresetResources catalog(Source... sources) {
        Map<String, Source> files = new HashMap<>();
        for (Source item : sources) files.put(item.path(), item);
        return new HudPresetResources(files);
    }

    private HudPresetRepository repo(Source... sources) {
        return new HudPresetRepository(dir, catalog(sources), false);
    }

    private PathPackResources pack(String name) {
        var location = new PackLocationInfo(name, Component.literal(name), PackSource.DEFAULT, Optional.empty());
        return new PathPackResources(location, dir.resolve(name));
    }

    @Test void startupDefersLocalPresetLookupUntilResourcesAreReady() throws Exception {
        var local = source("local", PARENT, null);
        Files.writeString(dir.resolve("local.json"), local.json().toString());
        var early = new HudPresetRepository(dir, current(), true);
        assertFalse(early.ready());
        assertNull(early.info(PARENT));
        assertSame(early.resolve(DEFAULT_UUID).result(), early.load(PARENT));

        var ready = new HudPresetRepository(dir, catalog(), true);
        assertTrue(ready.ready());
        assertSame(ready.resolve(PARENT).result(), ready.load(PARENT));
        assertTrue(ready.load(CHILD_ID).issues().stream()
                .anyMatch(issue -> issue.message().contains("Missing preset " + CHILD_ID)));
    }

    @Test void packagedPresetsKeepTheirIdentityAndParentChains() throws Exception {
        Path assets = Path.of(Objects.requireNonNull(getClass().getResource("/assets/music_hud/hud/layout/horizontal.json")).toURI());
        Path root = assets.getParent().getParent().getParent().getParent().getParent();
        var location = new PackLocationInfo("music_hud", Component.literal("Music HUD"), PackSource.DEFAULT, Optional.empty());
        try (var manager = new MultiPackResourceManager(PackType.CLIENT_RESOURCES,
                List.of(new PathPackResources(location, root)))) {
            var snapshot = new HudPresetReloadListener().prepare(manager, null);
            assertEquals(8, snapshot.sources.size());
            assertFalse(snapshot.sources.containsKey("a0000000-0000-4000-8000-000000000001"));
            Files.copy(assets, dir.resolve("horizontal.json"));
            var r = new HudPresetRepository(dir, snapshot, false);
            assertEquals(8, r.list().size());
            assertEquals("3529991a-78f9-4604-bb03-8581e9214c89", r.resolve("default").uuid());
            assertSame(r.resolve("horizontal"), r.resolve("default"));
            HudPresetRepository.Info aDefault = r.info("default");
            if (aDefault != null) {
                assertEquals("Horizontal", aDefault.name());
            }
            assertEquals(DEFAULT_UUID, r.effective("missing").uuid());
            assertEquals(3, r.list().stream().filter(i -> i.parent() == null).count());
            for (var info : r.list()) {
                assertTrue(info.builtin());
                var draft = r.resolve(info.uuid());
                assertTrue(draft.result().ok());
                assertFalse(draft.unmatchedReferences());
                assertEquals(info.parent() == null, draft.raw().has("root"));
                assertEquals(info.parent() != null, draft.raw().has("overrides"));
                checkIds(draft.document().root());
                if (info.parent() != null) {
                    HudPresetRepository.Info infoed = r.info(info.parent());
                    if (infoed != null) {
                        assertEquals(info.name().split(" ")[0], infoed.name());
                    }
                }
            }
        }
    }

    private static void checkIds(NodeDoc node) {
        assertTrue(node.id().matches("[a-f0-9]{12}"));
        assertNotEquals(node.id(), node.name());
        if (node instanceof NodeDoc.BoxDoc box) box.children().forEach(HudResourcePresetsTest::checkIds);
    }

    @Test void renameKeepsInheritedStyleAndQuickReferencesAcrossReload() throws Exception {
        var parent = bundled("vertical");
        var glass = bundled("vertical_glass");
        var separated = bundled("vertical_separated");
        var r = repo(parent, glass, separated);
        String id = parent.json().get("uuid").getAsString();
        var start = r.resolve(id);
        NodeDoc timeRow = HudPresetFixtures.findByName(start.document().root(), "timeRow");
        assert timeRow != null;
        String row = timeRow.id();
        var key = new PresetDraft.Key(row, "gap");
        var child = r.resolve(glass.json().get("uuid").getAsString());
        assertTrue(r.save(child.set(key, new JsonPrimitive(13), true).toggle(key)));
        var renamed = HudLayoutEdits.rename(start.document(), row, "timeline");
        assertEquals(row, renamed.selectedId());
        assertEquals(start.document().root().id(), renamed.document().root().id());
        assertTrue(r.save(start.withDocument(renamed.document())));
        var reopened = repo(parent, glass, separated);
        for (var item : reopened.descendants(id)) {
            var next = reopened.resolve(item.uuid());
            assertFalse(next.unmatchedReferences());
            assertEquals("timeline", HudLayoutEdits.findNode(next.document().root(), row).name());
        }
        assertEquals(13, reopened.resolve(child.uuid()).value(key).getAsInt());
        assertTrue(reopened.resolve(child.uuid()).pinned(key));
        HudPresetRepository.Info info = reopened.info(separated.json().get("uuid").getAsString());
        assert info != null;
        assertFalse(info.shadow());
    }

    @Test void horizontalBackgroundPinsAndOverridesStayIndependent() throws Exception {
        var r = repo(bundled("horizontal_glass"), bundled("horizontal_separated"));
        var horizontal = r.resolve("horizontal");
        var glass = r.resolve("b90612ad-31d8-473a-ac2e-c396fc2e55f7");
        var separated = r.resolve("3c5bbdcf-31a6-4ab9-bc63-28054265dd75");
        var mix = new PresetDraft.Key(horizontal.document().root().id(), "background.mix");
        var darken = new PresetDraft.Key(horizontal.document().root().id(), "background.darken");
        var overlay = new PresetDraft.Key(horizontal.document().root().id(), "background.blackOverlay");
        var blur = new PresetDraft.Key(horizontal.document().root().id(), "background.blur");
        assertNotNull(horizontal.document().root().style().background());
        assertTrue(glass.pinned(mix));
        assertEquals(.5f, glass.value(mix).getAsFloat());
        BackgroundDoc background = glass.document().root().style().background();
        if (background != null) {
            assertEquals(.2f, background.vividnessMix());
        }
        assertNull(separated.document().root().style().background());
        for (String name : List.of("coverWrapper", "content")) {
            String id = separated.document().root().children().stream().filter(n -> n.name().equals(name))
                    .findFirst().orElseThrow().id();
            assertEquals(.5f, separated.value(new PresetDraft.Key(id, overlay.key())).getAsFloat());
        }

        assertTrue(r.save(horizontal.set(blur, new JsonPrimitive(12), true).toggle(blur)));
        var inherited = r.resolve(glass.uuid());
        assertTrue(inherited.inheritedPin(blur));
        assertEquals(12, inherited.value(blur).getAsInt());
        assertTrue(r.save(inherited.toggle(darken).toggle(overlay).set(darken, new JsonPrimitive(.3), true)));
        var edited = r.resolve(glass.uuid());
        assertTrue(edited.pinned(darken) && edited.pinned(overlay));
        assertEquals(.3f, edited.value(darken).getAsFloat());
        assertEquals(.5f, edited.value(overlay).getAsFloat());
        assertTrue(r.reset(glass.uuid(), false));
        assertEquals(inherited.quick(), r.resolve(glass.uuid()).quick());
        assertEquals(inherited.document(), r.resolve(glass.uuid()).document());
    }

    private Source bundled(String name) throws Exception {
        String path = "hud/layout/" + name + ".json";
        var file = Path.of(Objects.requireNonNull(getClass().getResource("/assets/music_hud/" + path)).toURI());
        return new Source(path, "music_hud", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test void minecraftResourcePriorityAndNamespaceFiltering() throws Exception {
        Path low = Files.createDirectories(dir.resolve("low/assets/music_hud/hud/layout"));
        Path high = Files.createDirectories(dir.resolve("high/assets/music_hud/hud/layout"));
        Path other = Files.createDirectories(dir.resolve("high/assets/other/hud/layout"));
        Files.writeString(low.resolve("z.json"), source("old", PARENT, null).json().toString());
        Files.writeString(high.resolve("z.json"), source("new", PARENT, null).json().toString());
        Files.writeString(low.resolve("a.json"), source("child", CHILD_ID, PARENT).json().toString());
        Files.writeString(high.resolve(HudPresetRepository.DEFAULT_ID + ".json"), "{");
        Files.writeString(high.resolve("skip.txt"), source("text", UUID.randomUUID().toString(), null).json().toString());
        Files.writeString(other.resolve("other.json"), source("other", UUID.randomUUID().toString(), null).json().toString());
        var listener = new HudPresetReloadListener();
        try (var manager = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(pack("low"), pack("high")))) {
            var snapshot = listener.prepare(manager, null);
            assertEquals(3, snapshot.sources.size());
            assertEquals("high", snapshot.sources.get(PARENT).pack());
            var r = new HudPresetRepository(dir, snapshot, false);
            HudPresetRepository.Info info = r.info(PARENT);
            if (info != null) {
                assertEquals("new", info.name());
            }
            assertEquals(2, r.resolve(CHILD_ID).document().scale());
            assertNotNull(r.resolve("default").document());
        }
        try (var manager = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(pack("low")))) {
            assertEquals("low", listener.prepare(manager, null).sources.get(PARENT).pack());
        }
    }

    @Test void rawChildSurvivesPromotionOverridesAndRemoval() throws Exception {
        var parent = source("z_parent", PARENT, null);
        var local = repo(parent);
        String id = local.create(PARENT, CHILD, "Child");
        var file = dir.resolve("child.json");
        var child = new Source("hud/layout/a.json", "pack",
                JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        Files.delete(file);
        var r = repo(child, parent);
        HudPresetRepository.Info infoed = r.info(id);
        if (infoed != null) {
            assertEquals(PARENT, infoed.parent());
        }
        HudPresetRepository.Info info = r.info(id);
        if (info != null) {
            assertTrue(info.builtin());
        }
        assertFalse(r.rename(id, "No"));
        assertFalse(r.delete(id, true));
        assertTrue(r.save(r.resolve(PARENT).set(SCALE, new JsonPrimitive(3), true)));
        assertEquals(3, repo(child, parent).resolve(id).document().scale());
        assertTrue(r.save(r.resolve(id).toggle(SCALE)));
        var override = dir.resolve("child.json");
        var stored = JsonParser.parseString(Files.readString(override)).getAsJsonObject();
        assertEquals(new JsonPrimitive(true), stored.get("override"));
        assertFalse(Files.exists(dir.resolve("overrides")));
        assertEquals(PARENT, stored.get("parent").getAsString());
        assertFalse(stored.has("scale"));
        assertFalse(r.reset(id, true));
        assertFalse(r.saveDetached(r.resolve(id).detached(), PARENT));
        var removed = repo(parent);
        assertNull(removed.info(id));
        assertEquals(DEFAULT_UUID, removed.effective(id).uuid());
        assertTrue(Files.exists(override));
        var restored = repo(child, parent);
        assertEquals(id, restored.effective(id).uuid());
        assertTrue(restored.resolve(id).pinned(SCALE));
        assertTrue(restored.reset(id, false));
        assertFalse(Files.exists(override));
        assertFalse(restored.resolve(id).pinned(SCALE));
        assertEquals(3, restored.resolve(id).document().scale());
        assertTrue(restored.reset(PARENT, false));
        assertEquals(2, restored.resolve(id).document().scale());
    }

    @Test void defaultNameIsIndependentOfItsReservedIdentity() {
        HudPresetRepository.Info infoed = repo().info("default");
        if (infoed != null) {
            assertEquals("Horizontal", infoed.name());
        }
        var root = source(HudPresetRepository.DEFAULT_ID, DEFAULT_UUID, null);
        root.json().remove("name");
        HudPresetRepository.Info info = repo(root).info("default");
        if (info != null) {
            assertEquals("Horizontal", info.name());
        }
        root.json().addProperty("name", "Pack default");
        HudPresetRepository.Info aDefault = repo(root).info("default");
        if (aDefault != null) {
            assertEquals("Pack default", aDefault.name());
        }
    }

    @Test void defaultIdentityAndDeterministicDuplicates() {
        var original = repo().resolve("default").document();
        var bad = source(HudPresetRepository.DEFAULT_ID, DEFAULT_UUID, null);
        bad.json().addProperty("scale", -1);
        assertEquals(original, repo(bad).resolve("default").document());
        assertEquals(original, repo(source(HudPresetRepository.DEFAULT_ID, PARENT, null)).resolve("default").document());
        assertEquals(original, repo(source(HudPresetRepository.DEFAULT_ID, DEFAULT_UUID, PARENT)).resolve("default").document());
        var r = repo(source(HudPresetRepository.DEFAULT_ID, DEFAULT_UUID, null), source("other", DEFAULT_UUID, null),
                source("z", PARENT, null), source("a", PARENT, null), source("bad", "bad", null));
        assertEquals(2, r.list().size());
        assertEquals(2, r.resolve("default").document().scale());
        HudPresetRepository.Info info = r.info(PARENT);
        if (info != null) {
            assertEquals("a", info.name());
        }
    }

    @Test void legacyDefaultDoesNotMaskOrFollowTheNewDefault() throws Exception {
        var resource = source(HudPresetRepository.DEFAULT_ID, DEFAULT_UUID, null);
        var legacy = resource.json().deepCopy();
        legacy.remove("uuid");
        legacy.remove("name");
        legacy.addProperty("scale", 3);
        Path path = dir.resolve("default.json");
        Files.writeString(path, legacy.toString());
        var r = repo(resource);
        String old = "a0000000-0000-4000-8000-000000000001";
        assertEquals(3, r.resolve(old).document().scale());
        HudPresetRepository.Info info = r.info(old);
        if (info != null) {
            assertFalse(info.builtin());
        }
        assertEquals(2, r.resolve("default").document().scale());
        String saved = Files.readString(path);
        assertTrue(r.save(r.resolve("default").set(SCALE, new JsonPrimitive(4), true)));
        assertEquals(4, repo(resource).resolve(DEFAULT_UUID).document().scale());
        assertTrue(r.reset(DEFAULT_UUID, false));
        assertEquals(2, r.resolve("default").document().scale());
        assertEquals(saved, Files.readString(path));
    }

    @Test void overrideNamesMigrateWithoutStealingLocalAliasesOrOtherFiles() throws Exception {
        var parent = source("My Layout", PARENT, null);
        var other = source("My-Layout", CHILD_ID, null);
        Path overrides = Files.createDirectories(dir.resolve("overrides"));
        Path legacy = overrides.resolve(PARENT + ".json");
        var old = parent.json().deepCopy();
        old.addProperty("scale", 3);
        Files.writeString(legacy, old.toString());
        var r = repo(parent, other);
        Path migrated = dir.resolve("my_layout.json");
        assertFalse(Files.exists(legacy));
        assertFalse(Files.exists(overrides));
        old.addProperty("override", true);
        assertEquals(old, JsonParser.parseString(Files.readString(migrated)));
        assertEquals(3, r.resolve(PARENT).document().scale());
        assertTrue(r.save(r.resolve(CHILD_ID).set(SCALE, new JsonPrimitive(4), true)));
        Path second = dir.resolve("my_layout_2.json");
        assertTrue(Files.exists(second));
        String local = r.create(PARENT, CHILD, "My_Layout");
        assertEquals(local, repo(parent, other).resolve("my_layout_3").uuid());
        assertFalse(JsonParser.parseString(Files.readString(dir.resolve("my_layout_3.json")))
                .getAsJsonObject().has("override"));

        Path custom = dir.resolve("custom.json");
        Files.move(second, custom);
        var reloaded = repo(parent, other);
        assertEquals(4, reloaded.resolve(CHILD_ID).document().scale());
        assertTrue(reloaded.save(reloaded.resolve(CHILD_ID).set(SCALE, new JsonPrimitive(5), true)));
        assertEquals(5, repo(parent, other).resolve(CHILD_ID).document().scale());
        assertTrue(reloaded.reset(CHILD_ID, false));
        assertFalse(Files.exists(custom));
        assertTrue(Files.exists(migrated));
    }

    @Test void conflictingOverrideFilesAndStaleSessionsCannotOverwriteEachOther() throws Exception {
        var parent = source("compact", PARENT, null);
        var first = repo(parent);
        var second = repo(parent);
        assertTrue(first.save(first.resolve(PARENT).set(SCALE, new JsonPrimitive(3), true)));
        assertFalse(second.save(second.resolve(PARENT).set(SCALE, new JsonPrimitive(4), true)));
        Path file = dir.resolve("compact.json");
        Path duplicate = Files.copy(file, dir.resolve("copy.json"));
        var conflict = repo(parent);
        assertEquals(2, conflict.resolve(PARENT).document().scale());
        assertFalse(conflict.writable(PARENT));
        assertFalse(conflict.reset(PARENT, false));
        assertFalse(first.reset(PARENT, false));
        assertTrue(Files.exists(duplicate));
        assertTrue(Files.exists(file));
    }

    @Test void namedLegacyOverrideWaitsForResourceAndPreservesUnmarkedCopy() throws Exception {
        var parent = source("compact", PARENT, null);
        Path original = dir.resolve("compact.json");
        String before = parent.json().toString();
        Files.writeString(original, before);
        Path old = Files.createDirectories(dir.resolve("overrides")).resolve("compact.json");
        var edited = parent.json().deepCopy();
        edited.addProperty("scale", 4);
        Files.writeString(old, edited.toString());
        assertEquals(2, repo().resolve(PARENT).document().scale());
        assertTrue(Files.exists(old));
        assertEquals(4, repo(parent).resolve(PARENT).document().scale());
        assertFalse(Files.exists(old));
        Path migrated = dir.resolve("compact_2.json");
        assertTrue(JsonParser.parseString(Files.readString(migrated)).getAsJsonObject().get("override").getAsBoolean());
        assertEquals(2, repo().resolve(PARENT).document().scale());
        var restored = repo(parent);
        assertEquals(4, restored.resolve(PARENT).document().scale());
        assertTrue(restored.reset(PARENT, false));
        assertFalse(Files.exists(migrated));
        assertEquals(before, Files.readString(original));
    }

    @Test void brokenOverridesArePreservedUntilReset() throws Exception {
        var parent = source("p", PARENT, null);
        var child = source("c", CHILD_ID, PARENT);
        Path path = Files.createDirectories(dir.resolve("overrides")).resolve(CHILD_ID + ".json");
        var malformed = child.json().deepCopy();
        malformed.addProperty("scale", -1);
        for (String text : List.of("{", parent.json().toString(), malformed.toString(),
                source("c", CHILD_ID, DEFAULT_UUID).json().toString())) {
            Files.createDirectories(path.getParent());
            Files.writeString(path, text);
            var r = repo(parent, child);
            assertEquals(2, r.resolve(CHILD_ID).document().scale());
            HudPresetRepository.Info info = r.info(CHILD_ID);
            if (info != null) {
                assertTrue(info.shadow());
            }
            assertFalse(r.save(r.resolve(CHILD_ID).toggle(SCALE)));
            assertEquals(text, Files.readString(path));
            assertTrue(r.reset(CHILD_ID, false));
        }
        Files.writeString(Files.createDirectories(dir.resolve("overrides")).resolve(DEFAULT_UUID + ".json"), "{");
        var r = repo();
        assertNotNull(r.resolve("default").document());
        assertFalse(r.writable(DEFAULT_UUID));
        assertTrue(r.reset(DEFAULT_UUID, false));
    }

    @Test void invalidChainsCannotBindToLocalParents() {
        var r = repo(source("a", PARENT, CHILD_ID), source("b", CHILD_ID, PARENT));
        assertThrows(IllegalArgumentException.class, () -> r.resolve(CHILD_ID));
        String user = r.create("default", CHILD, "Local");
        var missing = repo(source("c", CHILD_ID, user));
        assertEquals(DEFAULT_UUID, missing.effective(CHILD_ID).uuid());
        assertTrue(missing.delete(user, true));
        assertFalse(Files.exists(dir.resolve("local.json")));
    }

    @Test void updatedResourceQuietlySupersedesOlderLocalCopy() throws Exception {
        var preset = source("compact", PARENT, null);
        var file = dir.resolve("compact.json");
        String original = preset.json().toString();
        Files.writeString(file, original);
        preset.json().addProperty("scale", 3);

        var logger = Logger.getLogger(HudPresetRepository.class.getName());
        var warnings = new ByteArrayOutputStream();
        var handler = new StreamHandler(warnings, new SimpleFormatter());
        handler.setLevel(Level.WARNING);
        logger.addHandler(handler);
        try {
            var updated = repo(preset);
            assertEquals(3, updated.resolve(PARENT).document().scale());
            HudPresetRepository.Info info = updated.info(PARENT);
            assert info != null;
            assertFalse(info.shadow());
            assertTrue(updated.writable(PARENT));
        } finally {
            logger.removeHandler(handler);
            handler.close();
        }
        assertEquals("", warnings.toString());
        assertEquals(original, Files.readString(file));
        assertEquals(2, repo().resolve(PARENT).document().scale());
    }

    @Test void localCollisionNeverOverwritesOriginal() throws Exception {
        String user = repo().create("default", CHILD, "Original");
        var file = dir.resolve("original.json");
        String before = Files.readString(file);
        var r = repo(source("pack", user, null));
        HudPresetRepository.Info infoed = r.info(user);
        if (infoed != null) {
            assertTrue(infoed.builtin());
        }
        assertTrue(r.save(r.resolve(user).toggle(SCALE)));
        assertEquals(before, Files.readString(file));
        HudPresetRepository.Info info = repo().info(user);
        if (info != null) {
            assertEquals("Original", info.name());
        }
        assertEquals(repo().resolve("default").pinned(SCALE), repo().resolve(user).pinned(SCALE));
    }

    @Test void staleAncestorBlocksSaveButUnrelatedReloadDoesNot() throws Exception {
        var previous = current();
        try {
            var parent = source("p", PARENT, null);
            var child = source("c", CHILD_ID, PARENT);
            publish(catalog(parent, child));
            var r = new HudPresetRepository(dir, current(), true);
            String id = r.create(CHILD_ID, CHILD, "Local");
            var draft = r.resolve(id).toggle(SCALE);
            publish(catalog(parent, child, source("more", UUID.randomUUID().toString(), null)));
            assertFalse(r.stale(id));
            assertTrue(r.save(draft));
            String before = Files.readString(dir.resolve("local.json"));
            parent.json().addProperty("scale", 4);
            publish(catalog(parent, child));
            assertTrue(r.stale(id));
            assertFalse(r.save(draft.toggle(SCALE)));
            assertFalse(r.saveDetached(draft.detached(), CHILD_ID));
            assertEquals(before, Files.readString(dir.resolve("local.json")));
            publish(catalog());
            assertTrue(r.stale(id));
        } finally {
            publish(previous);
        }
    }
}
