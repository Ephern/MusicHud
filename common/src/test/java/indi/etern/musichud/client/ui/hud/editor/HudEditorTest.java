package indi.etern.musichud.client.ui.hud.editor;

import com.google.gson.JsonPrimitive;
import indi.etern.musichud.client.ui.hud.editor.HudStructurePanel.TreeRow;
import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import indi.etern.musichud.client.ui.hud.layout.FlexDirection;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutDocument;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetFixtures;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.layout.doc.Length;
import indi.etern.musichud.client.ui.hud.layout.doc.SizeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.StyleDoc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static indi.etern.musichud.client.ui.hud.editor.HudTreeDragController.DropZone.*;
import static indi.etern.musichud.client.ui.hud.editor.HudTreeDragController.insertionSlot;
import static org.junit.jupiter.api.Assertions.*;

class HudEditorTest {
    private final HudLayoutDocument original = new HudLayoutDocument(1, 1f,
            new NodeDoc.BoxDoc("root", FlexDirection.ROW, StyleDoc.EMPTY, List.of()));

    @Test
    void backgroundGroupsFollowTheContainerSwitch() {
        var enabled = new HudInspectorPanel.InspectorTarget(true, null, true, true);
        var disabled = new HudInspectorPanel.InspectorTarget(true, null, true, false);
        var nested = new HudInspectorPanel.InspectorTarget(true, null, false, false);
        assertTrue(HudInspectorPanel.SHOW_BACKGROUND.test(enabled));
        assertTrue(HudInspectorPanel.SHOW_BACKGROUND_PARAMS.test(enabled));
        assertTrue(HudInspectorPanel.SHOW_BACKGROUND.test(disabled));
        assertFalse(HudInspectorPanel.SHOW_BACKGROUND_PARAMS.test(disabled));
        assertFalse(HudInspectorPanel.SHOW_BACKGROUND.test(nested));
    }

    @Test
    void rootSizeModesAndDirectionalChoices() {
        assertArrayEquals(new String[]{"fixed", "wrap"}, SizeControls.modeOptions(true));
        assertArrayEquals(new String[]{"fixed", "wrap", "match"}, SizeControls.modeOptions(false));
        assertArrayEquals(new String[]{"row", "column"}, InspectorControls.options("direction"));
        assertTrue(InspectorControls.vertical("alignItems", original, "root"));
        assertFalse(InspectorControls.vertical("justifyContent", original, "root"));
        var nested = new NodeDoc.BoxDoc("inner", FlexDirection.ROW, StyleDoc.EMPTY, List.of());
        var column = original.withRoot(new NodeDoc.BoxDoc("outer", FlexDirection.COLUMN, StyleDoc.EMPTY, List.of(nested)));
        assertFalse(InspectorControls.vertical("alignItems", column, "outer"));
        assertTrue(InspectorControls.vertical("justifyContent", column, "outer"));
        assertFalse(InspectorControls.vertical("alignSelf", column, "inner"));
        assertTrue(InspectorControls.vertical("alignItems", column, "inner"));
    }

    @Test
    void sizeModesRememberFixedValuesAndBoundsPerNode() {
        var cache = new java.util.HashMap<String, SizeDoc>();
        var bounded = SizeControls.edit(SizeDoc.WRAP, "min", "4du");
        bounded = SizeControls.edit(bounded, "max", "32px");
        SizeDoc match = null;
        if (bounded != null) {
            match = SizeControls.switchMode(cache, "cover", bounded, "match");
        }
        if (match != null) {
            assertEquals(Length.du(4), match.min());
        }
        if (match != null) {
            assertEquals(Length.px(32), match.max());
        }
        if (match == null) throw new IllegalStateException();
        var fixed = SizeControls.switchMode(cache, "cover", match, "fixed");
        assertEquals(SizeDoc.fixed(Length.du(10)), fixed);
        fixed = SizeControls.edit(fixed, "value", "12px");
        assertEquals(SizeDoc.fixed(Length.px(12)), fixed);
        if (fixed != null) {
            assertEquals(bounded, SizeControls.switchMode(cache, "cover", fixed, "wrap"));
        }
        assertEquals(SizeDoc.fixed(Length.du(10)), SizeControls.switchMode(cache, "head", SizeDoc.WRAP, "fixed"));
        assertEquals(fixed, SizeControls.switchMode(cache, "cover", bounded, "fixed"));
        SizeDoc max = SizeControls.edit(bounded, "max", "");
        if (max != null) {
            assertNull(max.max());
        }
        assertNull(SizeControls.edit(bounded, "min", "invalid"));
        assertNull(SizeControls.edit(fixed, "min", "2"));
    }

    private static HudEditorSession editChild(HudPresetRepository repo, String id) {
        return editChild(repo, () -> id);
    }

    private static HudEditorSession editChild(HudPresetRepository repo, java.util.function.Supplier<String> active) {
        var session = new HudEditorSession(repo, active, new HudEditorSession.Listener() {
            public void commitInspectorEdits() {}
            public void selectionChanged() {}
            public void documentChanged(boolean styleOnly) {}
            public void refreshInspector() {}
        });
        session.draft = session.preset.document();
        session.initializeDraft();
        return session;
    }

    @Test
    void cleanupOnlyRemovesMissingElementsAndCanBeUndone(@TempDir Path dir) {
        var repo = HudPresetFixtures.open(dir);
        var source = repo.create(HudPresetRepository.DEFAULT_ID, HudPresetRepository.Creation.EMPTY, "Parent");
        var parent = editChild(repo, source);
        parent.addBox(FlexDirection.ROW);
        String oldId = parent.selectedId;
        NodeDoc node = HudEditorSession.findNode(parent.draft.root(), oldId);
        assert node != null;
        String name = node.name();
        assertTrue(parent.saveDraft());
        var child = repo.create(source, HudPresetRepository.Creation.CHILD, "Child");
        var key = new PresetDraft.Key(oldId, "gap");
        var valid = new PresetDraft.Key(parent.draft.root().id(), "gap");
        assertTrue(repo.save(repo.resolve(child).set(key, new JsonPrimitive(7), true).toggle(key)
                .set(valid, new JsonPrimitive(4), true).toggle(valid).moveQuick(2, 0)));
        parent.deleteSelection();
        parent.addBox(FlexDirection.ROW);
        assertNotEquals(oldId, parent.selectedId);
        NodeDoc nodeDoc = HudEditorSession.findNode(parent.draft.root(), parent.selectedId);
        assert nodeDoc != null;
        assertEquals(name, nodeDoc.name());
        assertTrue(parent.saveDraft());

        var active = new AtomicReference<>(child);
        var editor = editChild(repo, active::get);
        assertTrue(editor.preset.unmatchedReferences());
        assertFalse(editor.preset.pinned(key));
        editor.setScale("2");
        var before = editor.draft;
        var quick = editor.preset.quick();
        assertFalse(editor.canCopy());
        editor.cleanMissingSettings();
        assertFalse(editor.preset.unmatchedReferences());
        assertEquals(before, editor.draft);
        assertEquals(quick, editor.preset.quick());
        editor.undo();
        assertTrue(editor.preset.unmatchedReferences());
        editor.redo();
        assertTrue(editor.saveDraft());
        var saved = HudPresetFixtures.open(dir).resolve(child);
        assertTrue(saved.child());
        assertFalse(saved.unmatchedReferences());
        assertEquals(quick, saved.quick());
        assertEquals(4, saved.value(valid).getAsInt());
        assertEquals(2f, saved.document().scale());
    }

    @Test
    void builtinCopyKeepsDraftAndIsolatesHistoryAndSaves(@TempDir Path dir) {
        String source = "00000000-0000-4000-8000-000000000003";
        var active = new AtomicReference<>(source);
        var repo = HudPresetFixtures.withBuiltinChild(dir, source);
        var session = editChild(repo, active::get);
        assertFalse(session.canDetach());
        assertTrue(session.canCopy());
        session.setScale("2");
        session.togglePin(session.key("width"));
        var pins = session.preset.quick();
        assertFalse(session.copyIndependent("", active::set));
        assertTrue(session.locked());
        assertTrue(session.history.canUndo());
        assertTrue(session.copyIndependent("Independent", active::set));
        assertNotEquals(source, active.get());
        assertFalse(session.locked());
        assertFalse(session.stale());
        assertFalse(session.history.canUndo());
        assertFalse(session.history.canRedo());
        assertEquals(pins, session.preset.quick());
        assertEquals(2f, session.draft.scale());
        session.addBox(FlexDirection.COLUMN);
        session.undo();
        assertEquals(active.get(), session.preset.uuid());
        session.redo();
        session.updateValidation();
        assertTrue(session.saveDraft());
        var reopened = HudPresetFixtures.withBuiltinChild(dir, source);
        HudPresetRepository.Info info = reopened.info(source);
        assert info != null;
        assertFalse(info.shadow());
        assertEquals(1f, reopened.resolve(source).document().scale());
        assertEquals(session.draft, reopened.resolve(active.get()).document());
    }

    @Test
    void detachIsOneUndoStepBetweenStyleAndStructureEdits(@TempDir Path dir) {
        var repo = HudPresetFixtures.open(dir);
        var id = repo.create(HudPresetRepository.DEFAULT_ID, HudPresetRepository.Creation.CHILD, "Glass");
        var child = repo.create(id, HudPresetRepository.Creation.CHILD, "Nested");
        var session = editChild(repo, id);
        var initial = session.preset;
        session.setScale("2");
        var styled = session.preset;
        assertTrue(session.canDetach());
        session.detach();
        assertFalse(session.locked());
        assertFalse(session.canDetach());
        assertTrue(HudPresetFixtures.open(dir).resolve(id).child());
        session.addBox(FlexDirection.COLUMN);
        var added = session.selectedId;
        assertTrue(added.matches("[0-9a-f]{12}"));
        session.undo();
        assertFalse(session.locked());
        assertEquals(session.draft.root().id(), session.selectedId);
        session.undo();
        assertTrue(session.locked());
        assertSame(styled, session.preset);
        session.undo();
        assertSame(initial, session.preset);
        session.redo();
        session.redo();
        assertFalse(session.locked());
        session.redo();
        assertEquals(added, session.selectedId);
        session.updateValidation();
        assertTrue(session.saveDraft());
        var reopened = HudPresetFixtures.open(dir);
        HudPresetRepository.Info infoed = reopened.info(id);
        if (infoed != null) {
            assertNull(infoed.parent());
        }
        HudPresetRepository.Info info = reopened.info(child);
        if (info != null) {
            assertEquals(id, info.parent());
        }
        assertEquals(2f, reopened.resolve(child).document().scale());
        assertNotNull(HudEditorSession.findNode(reopened.resolve(id).document().root(), added));
    }

    @Test
    void undoDetachThenSaveKeepsInheritanceAndPriorEdits(@TempDir Path dir) {
        var repo = HudPresetFixtures.open(dir);
        var id = repo.create(HudPresetRepository.DEFAULT_ID, HudPresetRepository.Creation.CHILD, "Glass");
        var session = editChild(repo, id);
        session.setScale("2");
        session.detach();
        session.undo();
        assertTrue(session.saveDraft());
        var saved = HudPresetFixtures.open(dir).resolve(id);
        assertTrue(saved.child());
        assertEquals(2f, saved.document().scale());
    }

    @Test
    void mergesConsecutiveChangesAndRestoresSelection() {
        HudEditorHistory history = new HudEditorHistory();
        history.record(original, "root", "style:root", 0);
        history.record(original.withScale(2), "root", "style:root", 799);
        var last = original.withScale(3);
        var previous = history.undo(last, "child");
        assertSame(original, previous.document());
        assertEquals("root", previous.selectedId());
        assertFalse(history.canUndo());
        var next = history.redo(original, "root");
        assertSame(last, next.document());
        assertEquals("child", next.selectedId());
    }

    @Test
    void mergeExpiresAndNewEditClearsRedo() {
        HudEditorHistory history = new HudEditorHistory();
        history.record(original, "root", "style:root", 0);
        history.record(original.withScale(2), "root", "style:root", 800);
        history.undo(original.withScale(3), "root");
        assertTrue(history.canUndo());
        assertTrue(history.canRedo());
        history.endMerge();
        history.record(original.withScale(2), "root", "style:root", 801);
        assertFalse(history.canRedo());
    }

    @Test
    void dropAfterBoxSkipsDescendantsButMarginEndsImmediately() {
        var box = new TreeRow("box", 1, "root", 0, true, 1, null, null, null, null);
        var child = new TreeRow("child", 2, "box", 0, false, 0, null, null, null, null);
        var margin = new TreeRow("end", 1, "root", 0, false, 0, null, null, null, "box");
        var rows = List.of(box, child, margin);
        assertEquals(0, insertionSlot(box, BEFORE, 0, rows));
        assertEquals(1, insertionSlot(box, INTO, 0, rows));
        assertEquals(2, insertionSlot(box, AFTER, 0, rows));
        assertEquals(1, insertionSlot(margin, AFTER, 0, List.of(margin, child)));
        assertEquals(3, insertionSlot(null, AFTER, 5, rows));
    }
}
