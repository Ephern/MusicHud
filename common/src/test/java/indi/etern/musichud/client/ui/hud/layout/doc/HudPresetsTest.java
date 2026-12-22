package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository.Creation.*;

@SuppressWarnings("DataFlowIssue")
class HudPresetsTest {
    @TempDir Path dir;
    private final JsonObject builtin = JsonParser.parseString("""
        {"version":1,"uuid":"%s","name":"Fixture",
         "scale":1.3,"quick":[{"node":"root","key":"scale"},{"node":"root","key":"visible"}],
         "root":{"id":"root","type":"box","direction":"row","visible":false,
         "background":{"mix":0.4,"blur":5},"children":[{"type":"leaf","id":"cover"}]}}
        """.formatted(HudPresetResources.DEFAULT_UUID)).getAsJsonObject();
    private final PresetDraft.Key scale = new PresetDraft.Key("", "scale");
    private final PresetDraft.Key visible = new PresetDraft.Key("root", "visible");
    private HudPresetRepository open() { return new HudPresetRepository(dir, builtin); }

    private static java.util.List<PresetDraft.Key> order(PresetDraft draft) {
        return draft.quick().asList().stream().map(e -> PresetDraft.Key.of(e.getAsJsonObject())).toList();
    }

    @Test void rootDragPreservesUnitsAndOnlyOverridesDraggedAxes() {
        builtin.addProperty("scale", 2);
        var root = builtin.getAsJsonObject("root");
        root.addProperty("width", 40);
        root.addProperty("height", "25px");
        var repo = open();
        var id = repo.create("default", CHILD, "Local");
        var start = repo.resolve(id);
        assertTrue(start.hasFixedRootAxis());
        var widthOnly = start.resizeRoot(10, 0);
        assertTrue(widthOnly.inherited(new PresetDraft.Key("root", "height")));
        var both = start.resizeRoot(10, -5);
        assertTrue(repo.save(both));
        var saved = open().resolve(id).document();
        assertEquals(2f, saved.scale());
        assertEquals(SizeDoc.fixed(Length.du(45)), saved.root().style().width());
        assertEquals(SizeDoc.fixed(Length.px(20)), saved.root().style().height());
        assertEquals(SizeDoc.fixed(Length.du(40)), start.document().root().style().width());
    }

    @Test void rootDragLeavesWrapAloneAndStopsAtOneGuiPixel() {
        var root = builtin.getAsJsonObject("root");
        var wrap = open().resolve("default");
        assertFalse(wrap.hasFixedRootAxis());
        assertSame(wrap, wrap.resizeRoot(10, 20));
        root.addProperty("height", "25px");
        var start = open().resolve("default");
        assertSame(start, start.resizeRoot(10, 0));
        var style = start.resizeRoot(10, -50).document().root().style();
        assertEquals(SizeDoc.WRAP, style.width());
        assertEquals(SizeDoc.fixed(Length.px(1)), style.height());
    }

    @Test void openingPresetFolderCreatesTheActualStorageDirectory() throws Exception {
        Path folder = dir.resolve("music-hud/layout");
        var repo = new HudPresetRepository(folder, builtin);
        assertFalse(Files.exists(folder));
        assertEquals(folder.toAbsolutePath(), repo.ensureDirectory());
        assertTrue(Files.isDirectory(folder));
        assertNotNull(repo.create("default", EMPTY, "Example"));
        assertTrue(Files.isRegularFile(repo.ensureDirectory().resolve("example.json")));
    }

    @Test void detachPreservesEffectiveValuesAndQuickMetadataAndChecksParent() {
        builtin.getAsJsonArray("quick").get(0).getAsJsonObject().addProperty("label", "Size");
        var repo = open();
        var id = repo.create("default", CHILD, "Local");
        var original = repo.resolve(id).set(scale, new JsonPrimitive(2), true).moveQuick(1, 0);
        var independent = original.detached();
        assertFalse(independent.child());
        assertFalse(independent.raw().has("quickOrder"));
        assertFalse(independent.inheritedPin(scale));
        assertEquals(original.quick(), independent.quick());
        assertEquals(original.document(), independent.document());
        assertFalse(repo.save(independent));
        assertFalse(repo.saveDetached(independent, id));
        assertTrue(repo.rename(id, "Renamed"));
        assertTrue(repo.saveDetached(independent, HudPresetResources.DEFAULT_UUID));
        var reopened = open();
        HudPresetRepository.Info info = reopened.info(id);
        if (info != null) {
            assertEquals("Renamed", info.name());
        }
        assertEquals(original.quick(), reopened.resolve(id).quick());
        assertEquals(original.document(), reopened.resolve(id).document());
        assertFalse(repo.saveDetached(independent, HudPresetResources.DEFAULT_UUID));
    }

    @Test void ordinaryQuickOrderKeepsMetadata() {
        builtin.getAsJsonArray("quick").get(0).getAsJsonObject().addProperty("label", "Scale");
        var repo = open();
        var original = repo.resolve("default");
        assertSame(original, original.moveQuick(1, 1));
        assertSame(original, original.moveQuick(-1, 0));
        assertTrue(repo.save(original.moveQuick(0, 1)));
        var saved = open().resolve("default");
        assertEquals(java.util.List.of(visible, scale), order(saved));
        assertEquals(original.quick().get(0), saved.quick().get(1));
        assertFalse(saved.raw().has("quickOrder"));
    }

    @Test void mixedOrderKeepsInheritedContentsAndAppendsNewKeys() {
        var repo = open();
        var id = repo.create("default", CHILD, "Mixed");
        var local = new PresetDraft.Key("cover", "visible");
        var added = new PresetDraft.Key("root", "margin");
        var mixed = repo.resolve(id).toggle(local).moveQuick(2, 1);
        assertTrue(repo.save(mixed));
        assertEquals(1, mixed.raw().getAsJsonArray("quick").size());
        assertTrue(mixed.raw().has("quickOrder"));
        assertFalse(mixed.moveQuick(1, 2).raw().has("quickOrder"));
        assertTrue(repo.save(repo.resolve("default").toggle(added)));
        var parent = repo.resolve("default").raw().deepCopy();
        parent.getAsJsonArray("quick").get(0).getAsJsonObject().addProperty("label", "Updated");
        assertTrue(repo.save(new PresetDraft(parent, null)));
        var loaded = open().resolve(id);
        assertEquals(java.util.List.of(scale, local, visible, added), order(loaded));
        assertTrue(loaded.inheritedPin(scale));
        assertEquals("Updated", loaded.quick().get(0).getAsJsonObject().get("label").getAsString());
        assertEquals(java.util.List.of(scale, local, added, visible), order(loaded.toggle(visible).toggle(visible)));
        var rebased = loaded.snapshot(id, "Mixed", repo.resolve("default"), true);
        assertEquals(1, rebased.getAsJsonArray("quick").size());
        assertEquals(loaded.quick(), new PresetDraft(rebased, repo.resolve("default")).quick());
        assertEquals(loaded.quick(), loaded.snapshot(id, "Detached", null, true).get("quick"));
    }

    @Test void realDefaultAndInheritedEdits() throws Exception {
        JsonObject real;
        try (var stream = getClass().getResourceAsStream("/assets/music_hud/" + HudPresetResources.DEFAULT_PATH)) {
            if (stream != null) {
                real = JsonParser.parseReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
                var r = new HudPresetRepository(dir, real);
                String id = r.create("default", CHILD, "Child");
                var draft = r.resolve(id);
                assertEquals(r.resolve("default").document(), draft.document());
                assertEquals(real.getAsJsonArray("quick").size(), draft.quick().size());
                String artists = HudPresetFixtures.findByName(draft.document().root(), "artists").id();
                var key = new PresetDraft.Key(artists, "fontSize");
                var changed = draft.set(key, new JsonPrimitive("8du"), true);
                assertTrue(r.save(changed.withDocument(changed.document())));
                assertEquals(8, r.resolve(id).value(key).getAsFloat());
                assertTrue(r.save(r.resolve("default").set(key, new JsonPrimitive(9), true)));
                assertEquals(8, r.resolve(id).value(key).getAsFloat());
                assertEquals(9, r.resolve(id).set(key, null, false).value(key).getAsFloat());
            }
        }
    }

    @Test void depthAndDuplicateIdentity() throws Exception {
        var r = open();
        String id = "default";
        for (int i = 1; i < 16; i++) id = r.create(id, CHILD, "child");
        assertNotNull(id);
        assertNull(r.create(id, CHILD, "too deep"));
        String last = id;
        Files.copy(dir.resolve("child_15.json"), dir.resolve("duplicate.json"));
        assertThrows(IllegalArgumentException.class, () -> open().resolve(last));
    }

    @Test void sparseRoundTripAndExplicitInput() {
        var r = open();
        String id = r.create("default", CHILD, "Child");
        var draft = r.resolve(id);
        assertTrue(draft.inherited(scale));
        assertFalse(draft.raw().has("root"));
        assertTrue(draft.raw().getAsJsonObject("overrides").isEmpty());
        assertTrue(draft.inheritedPin(scale));
        draft = draft.set(visible, new JsonPrimitive(true), false)
                .set(scale, new JsonPrimitive(1.3f), true)
                .set(new PresetDraft.Key("root","background.mix"), new JsonPrimitive(.2f), true)
                .toggle(scale);
        assertTrue(r.save(draft));
        var loaded = open().resolve(id);
        assertFalse(loaded.pinned(scale));
        assertFalse(loaded.inherited(scale));
        assertEquals(5, loaded.document().root().style().background().blur());
        assertTrue(loaded.value(visible).getAsBoolean());
        assertTrue(loaded.set(visible, new JsonPrimitive(false), false).inherited(visible));
        assertTrue(loaded.toggle(scale).inheritedPin(scale));
        assertThrows(IllegalArgumentException.class, () -> loaded.withDocument(loaded.document().withRoot(
                new NodeDoc.BoxDoc("root", loaded.document().root().direction(), StyleDoc.EMPTY, java.util.List.of()))));
        assertTrue(r.rename(id, "renamed"));
        assertEquals("renamed", open().info(id).name());
        assertTrue(Files.exists(dir.resolve("renamed.json")));
    }

    @Test void deleteRebasesGrandchildrenAndQuick() {
        var r = open();
        String middle = r.create("default", CHILD, "middle");
        assertTrue(r.save(r.resolve(middle).set(scale, new JsonPrimitive(2), false).toggle(visible)));
        String child = r.create(middle, CHILD, "child");
        String end = r.create(child, CHILD, "end");
        var before = r.resolve(end);
        assertTrue(r.delete(middle, false));
        assertEquals(before.document(), r.resolve(end).document());
        assertEquals(before.quick(), r.resolve(end).quick());
        assertTrue(r.delete(child, true));
        assertNull(r.info(end));
        assertFalse(r.delete(r.info("default").uuid(), true));
    }

    @Test void missingDefaultsAndStructureChanges() {
        var r = open();
        String child = r.create("default", CHILD, "child");
        var draft = r.resolve(child);
        var key = new PresetDraft.Key("cover", "visible");
        assertTrue(draft.set(key, new JsonPrimitive(true), false).inherited(key));
        var direction = new PresetDraft.Key("root", "direction");
        assertTrue(r.save(draft.set(direction, new JsonPrimitive("column"), false)));
        var doc = r.resolve("default").document();
        var parent = HudLayoutEdits.insert(doc, "root", 0,
                new NodeDoc.LeafDoc("progress", HudElementKind.PROGRESS, StyleDoc.EMPTY)).document();
        assertTrue(r.save(r.resolve("default").withDocument(parent)));
        var updated = r.resolve(child);
        assertEquals("progress", updated.document().root().children().getFirst().id());
        assertEquals("column", updated.value(direction).getAsString());
        assertTrue(r.save(updated.set(new PresetDraft.Key("progress", "visible"), new JsonPrimitive(false), false)));
        assertTrue(r.reset(child, false));
        assertEquals(parent, r.resolve(child).document());
    }

    @Test void createAvoidsDuplicateNamesButManualDuplicatesAreAllowed() {
        var r = open();
        String a = r.create("default", EMPTY, "未命名预设");
        String b = r.create("default", EMPTY, "未命名预设");
        String c = r.create(a, CHILD, "未命名预设");
        assertEquals("未命名预设 2", r.info(b).name());
        assertEquals("未命名预设 3", r.info(c).name());
        assertTrue(Files.exists(dir.resolve("未命名预设_3.json")));
        assertTrue(r.rename(b, "未命名预设"));
        assertTrue(r.rename(c, "未命名预设"));
        assertTrue(r.rename(a, " Compact Glass "));
        assertFalse(Files.exists(dir.resolve("未命名预设.json")));
        assertTrue(Files.exists(dir.resolve("compact_glass.json")));
        var reopened = open();
        assertEquals("Compact Glass", reopened.info(a).name());
        assertEquals(reopened.info(b).name(), reopened.info(c).name());
        assertEquals(a, reopened.info(c).parent());
        assertEquals(b, reopened.resolve("未命名预设_2").uuid());
        assertEquals(c, reopened.resolve("未命名预设_3").uuid());
        assertEquals(a, reopened.resolve("compact_glass").uuid());
        assertTrue(reopened.save(reopened.resolve(a).toggle(scale)));
        assertEquals(open().resolve(a).pinned(scale), open().resolve(c).pinned(scale));
    }

    @Test void filenamesCannotOverwriteReservedOrUnrelatedFiles() throws Exception {
        Files.writeString(dir.resolve("compact_glass.json"), "broken");
        var r = open();
        String id = r.create("default", COPY, "../Compact: Glass");
        assertEquals(id, open().resolve("compact_glass_2").uuid());
        assertEquals("broken", Files.readString(dir.resolve("compact_glass.json")));
        assertTrue(r.rename(id, "Default"));
        assertFalse(Files.exists(dir.resolve("default.json")));
        assertTrue(Files.exists(dir.resolve("default_2.json")));
        assertTrue(r.rename(id, "CON"));
        assertTrue(Files.exists(dir.resolve("preset_con.json")));
        assertTrue(r.rename(id, "///"));
        assertTrue(Files.exists(dir.resolve("preset.json")));
        assertTrue(r.rename(id, "长".repeat(300)));
        assertEquals("长".repeat(300), open().info(id).name());
        assertFalse(indi.etern.musichud.utils.ClientDataFileStore.writeNewString(dir.resolve("compact_glass.json"), "other"));
        assertEquals("broken", Files.readString(dir.resolve("compact_glass.json")));
    }

    @Test void migrateUuidFilesOnceAfterCheckingParentsAndConflicts() throws Exception {
        var r = open();
        String parent = r.create("default", COPY, "Horizontal");
        String child = r.create(parent, CHILD, "Horizontal Glass");
        String duplicate = r.create("default", COPY, "Duplicate");
        Path old = dir.resolve(child + ".json");
        Files.move(dir.resolve("horizontal_glass.json"), old);
        String before = Files.readString(old);
        Files.move(dir.resolve("horizontal.json"), dir.resolve("custom.json"));
        Files.copy(dir.resolve("duplicate.json"), dir.resolve(duplicate + ".json"));
        Files.writeString(dir.resolve("horizontal_glass.json"), "{}");
        var migrated = open();
        assertFalse(Files.exists(old));
        assertEquals(before, Files.readString(dir.resolve("horizontal_glass_2.json")));
        assertEquals("{}", Files.readString(dir.resolve("horizontal_glass.json")));
        assertTrue(Files.exists(dir.resolve(duplicate + ".json")));
        assertEquals(parent, migrated.info(child).parent());
        assertEquals(parent, migrated.resolve("custom").uuid());
        assertEquals(child, open().resolve("horizontal_glass_2").uuid());
        assertTrue(migrated.rename(child, "Glass"));
        assertTrue(Files.exists(dir.resolve("glass.json")));
        assertTrue(migrated.delete(child, false));
        assertFalse(Files.exists(dir.resolve("glass.json")));
    }

    @Test void legacyFilenameAndIdentitySurviveRename() throws Exception {
        var raw = builtin.deepCopy();
        raw.remove("uuid");
        raw.remove("name");
        Files.writeString(dir.resolve("legacy.json"), raw.toString());
        var repo = open();
        String id = repo.resolve("legacy").uuid();
        assertTrue(repo.rename(id, "renamed"));
        assertEquals(id, open().resolve("legacy").uuid());
    }

    @Test void nullAndBrokenParent() throws Exception {
        var r = open();
        String id = r.create("default", CHILD, "A");
        var key = new PresetDraft.Key("root","background");
        assertTrue(r.save(r.resolve(id).set(key, JsonNull.INSTANCE, true)));
        assertNull(open().resolve(id).value(key));
        var raw = r.resolve(id).raw().deepCopy();
        for (String parent : new String[]{id, java.util.UUID.randomUUID().toString()}) {
            raw.addProperty("parent", parent);
            Files.writeString(dir.resolve("a.json"), HudLayoutJsonCodec.stringify(raw));
            assertThrows(IllegalArgumentException.class, () -> open().resolve(id));
        }
    }

    @Test void shadowCopyAndDetach() {
        var r = open();
        assertTrue(r.save(r.resolve("default").set(scale, new JsonPrimitive(2), false)));
        String root = r.create("default", COPY, "copy");
        String child = r.create(root, CHILD, "child");
        assertTrue(r.reset(r.info("default").uuid(), false));
        assertEquals(1.3f, r.resolve("default").document().scale());
        assertTrue(r.delete(root, false));
        assertFalse(r.resolve(child).child());
        assertEquals(2, r.resolve(child).document().scale());
        assertTrue(r.resolve(r.create(child, EMPTY, "blank")).document().root().children().isEmpty());
    }
}
