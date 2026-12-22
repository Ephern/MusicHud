package indi.etern.musichud.client.ui.hud.editor;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.hud.layout.FlexDirection;
import indi.etern.musichud.client.ui.hud.layout.doc.HudElementKind;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutDocument;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutEdits;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutValidator;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.layout.doc.LayoutIssue;
import indi.etern.musichud.client.ui.hud.layout.doc.Length;
import indi.etern.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.StyleDoc;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.interfaces.ClientConfig;

import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class HudEditorSession {

    interface Listener {
        void commitInspectorEdits();
        void selectionChanged();
        void documentChanged(boolean styleOnly);
        void refreshInspector();
    }

    final HudPresetRepository repository;
    PresetDraft preset;
    private boolean dirty;
    private final Listener listener;
    private final Supplier<String> activeLayout;
    private String originalParent;
    final HudEditorHistory history = new HudEditorHistory();
    HudScene.EditorSnapshot snapshot;
    HudLayoutDocument draft;
    String selectedId;
    List<LayoutIssue> validationErrors = List.of();
    float appliedMultiplier = 1f;
    boolean released;

    HudEditorSession(HudScene scene, Listener listener) {
        this(new HudPresetRepository(), () -> ClientConfig.getInstance().getActiveLayout(), listener);
        scene.applyDocument(repository, preset.document());
    }

    HudEditorSession(HudPresetRepository repository, Supplier<String> activeLayout, Listener listener) {
        this.repository = repository;
        this.activeLayout = activeLayout;
        this.listener = listener;
        preset = repository.effective(activeLayout.get());
        HudPresetRepository.Info info = repository.info(preset.uuid());
        if (info != null) {
            originalParent = info.parent();
        } else {
            throw new IllegalStateException("Preset info is null");
        }
    }

    void initializeDraft() {
        if (draft == null) {
            draft = snapshot.document();
        }
        if (selectedId == null || findNode(draft.root(), selectedId) == null) {
            selectedId = draft.root().id();
        }
    }

    void select(String id) {
        if (id == null || id.equals(selectedId)) {
            return;
        }
        listener.commitInspectorEdits();
        selectedId = id;
        listener.selectionChanged();
    }

    HudElementKind currentKind() {
        NodeDoc node = draft == null ? null : findNode(draft.root(), selectedId);
        return node instanceof NodeDoc.LeafDoc leaf ? leaf.kind() : null;
    }

    StyleDoc currentStyle() {
        NodeDoc node = draft == null ? null : findNode(draft.root(), selectedId);
        return node == null ? StyleDoc.EMPTY : node.style();
    }

    String currentDirection(String id) {
        NodeDoc node = draft == null ? null : findNode(draft.root(), id);
        return node instanceof NodeDoc.BoxDoc box
                ? box.direction().name().toLowerCase(Locale.ROOT) : "row";
    }

    boolean locked() { return preset.child(); }

    boolean builtinChild() {
        var info = repository.info(preset.uuid());
        return locked() && info != null && info.builtin();
    }

    boolean canCopy() {
        return !released && draft != null && builtinChild()
                && !stale() && repository.writable(preset.uuid());
    }

    boolean canCleanMissingSettings() {
        return !released && draft != null && preset.unmatchedReferences()
                && !stale() && repository.writable(preset.uuid());
    }

    void cleanMissingSettings() {
        listener.commitInspectorEdits();
        if (!canCleanMissingSettings()) return;
        recordHistory(null);
        preset = preset.cleanMissingSettings();
        listener.documentChanged(false);
    }

    boolean copyIndependent(String name, Consumer<String> activate) {
        if (!canCopy()) return false;
        listener.commitInspectorEdits();
        updateValidation();
        if (!validationErrors.isEmpty()) return false;
        String id = repository.copyDraft(preset, name);
        if (id == null) return false;
        preset = repository.resolve(id);
        originalParent = null;
        draft = preset.document().withUnused(draft.unused());
        dirty = false;
        history.clear();
        activate.accept(id);
        listener.documentChanged(false);
        return true;
    }

    boolean canDetach() {
        if (released || draft == null || !locked() || stale()) return false;
        HudPresetRepository.Info info = repository.info(preset.uuid());
        if (info != null) {
            return !info.builtin() && repository.writable(preset.uuid());
        } else {
            throw new IllegalStateException("Preset info is null");
        }
    }

    void detach() {
        if (!canDetach()) return;
        listener.commitInspectorEdits();
        var independent = preset.detached();
        recordHistory(null);
        preset = independent;
        listener.documentChanged(false);
    }

    PresetDraft.Key key(String field) {
        return new PresetDraft.Key(selectedId, switch (field) {
            case "mix", "vividnessMix", "blackOverlay", "darken", "blur" -> "background." + field;
            case "fluid" -> "background";
            default -> field;
        });
    }

    void refreshPins() {
        listener.refreshInspector();
    }

    void moveQuick(int from, int to) {
        if (draft == null) return;
        var next = preset.moveQuick(from, to);
        if (next == preset) return;
        recordHistory(null);
        preset = next;
        listener.documentChanged(true);
    }

    void togglePin(PresetDraft.Key key) {
        if (draft == null) return;
        recordHistory(null);
        preset = preset.toggle(key);
        listener.documentChanged(true);
    }

    void setScale(String raw) {
        if (draft == null) return;
        if (raw.isBlank()) {
            if (!locked() || preset.inherited(key("scale"))) return;
            recordHistory(null);
            preset = preset.set(key("scale"), null, false);
        } else {
            float value;
            try {
                value = Float.parseFloat(raw);
            } catch (NumberFormatException ignored) {
                return;
            }
            if (!Float.isFinite(value) || value < .25f || value > 8) return;
            recordHistory("scale");
            preset = preset.set(key("scale"), new com.google.gson.JsonPrimitive(value), true);
        }
        draft = draft.withScale(preset.document().scale());
        listener.documentChanged(true);
    }

    void editInput(String field, String raw, Runnable edit) {
        if ("scale".equals(field)) {
            setScale(raw);
            return;
        }
        if (!locked() || "value".equals(field)) {
            edit.run();
            return;
        }
        var key = key(field);
        if (raw.isBlank()) {
            if (preset.inherited(key)) return;
            recordHistory(null);
            preset = preset.set(key, null, false);
            draft = preset.document().withUnused(draft.unused());
            listener.documentChanged(true);
        } else {
            var before = preset;
            edit.run();
            var value = preset.value(key);
            if (value != null && preset.inherited(key) && (before != preset ||
                    raw.equals(value.getAsString()) || raw.equals(value.getAsString() + "du"))) {
                if (before == preset) recordHistory(null);
                preset = preset.set(key, value, true);
            }
        }
    }

    void editStyle(java.util.function.UnaryOperator<StyleDoc> edit) {
        if (draft == null || selectedId == null) {
            return;
        }
        HudLayoutDocument updated = HudLayoutEdits.mapNode(draft, selectedId, edit);
        if (updated.equals(draft)) {
            return;
        }
        recordHistory("style:" + selectedId);
        draft = updated;
        preset = preset.withDocument(draft);
        listener.documentChanged(true);
    }

    void applyEdit(HudLayoutEdits.EditResult result) {
        if (draft == null || result == null || result.document() == null) {
            return;
        }
        HudLayoutDocument next = result.document();
        if (next.equals(draft)) {
            listener.refreshInspector();
            return;
        }
        if (locked() && !preset.matches(next)) return;
        recordHistory(null);
        draft = next;
        preset = preset.withDocument(draft);
        if (result.selectedId() != null) {
            selectedId = result.selectedId();
        }
        if (selectedId == null || findNode(draft.root(), selectedId) == null) {
            selectedId = draft.root().id();
        }
        listener.documentChanged(false);
    }

    void addBox(FlexDirection direction) {
        applyEdit(insertAtSelection(newBox(direction)));
    }

    void wrapSelection(FlexDirection direction) {
        if (draft == null || selectedId == null) {
            return;
        }
        applyEdit(HudLayoutEdits.wrap(draft, selectedId, direction));
    }

    void deleteSelection() {
        if (draft == null || selectedId == null || selectedId.equals(draft.root().id())) {
            return;
        }
        applyEdit(HudLayoutEdits.remove(draft, selectedId));
    }

    void restoreUnused(NodeDoc.LeafDoc leaf) {
        if (draft == null) {
            return;
        }
        applyEdit(insertAtSelection(leaf));
    }

    void commitRename(String oldId, String requested) {
        if (draft == null) {
            return;
        }
        NodeDoc node = findNode(draft.root(), oldId);
        if (!(node instanceof NodeDoc.BoxDoc)
                && !(node instanceof NodeDoc.LeafDoc leaf && leaf.kind().isText())) {
            return;
        }
        if (locked()) return;
        applyEdit(HudLayoutEdits.rename(draft, oldId, requested));
    }

    HudLayoutEdits.EditResult insertAtSelection(NodeDoc node) {
        if (draft == null || node == null) {
            return null;
        }
        NodeDoc selected = selectedId == null ? null : findNode(draft.root(), selectedId);
        if (selected instanceof NodeDoc.BoxDoc box) {
            return HudLayoutEdits.insert(draft, box.id(), -1, node);
        }
        if (selected != null) {
            String parentId = HudLayoutEdits.parentOf(draft, selected.id());
            int index = HudLayoutEdits.indexOf(draft, selected.id()) + 1;
            return HudLayoutEdits.insert(draft, parentId, index, node);
        }
        return HudLayoutEdits.insert(draft, draft.root().id(), -1, node);
    }

    private NodeDoc.BoxDoc newBox(FlexDirection direction) {
        if (draft == null) {
            return null;
        }
        String name = HudLayoutEdits.uniqueName(draft,
                direction == FlexDirection.ROW ? "row" : "col", null);
        return new NodeDoc.BoxDoc(HudLayoutEdits.newId(draft), name, direction, StyleDoc.EMPTY, List.of());
    }

    NodeDoc.LeafDoc newText() {
        if (draft == null) {
            return null;
        }
        String name = HudLayoutEdits.uniqueName(draft, "text", null);
        StyleDoc style = StyleDoc.EMPTY
                .with("template", "{name}")
                .with("fontSize", Length.du(7));
        return new NodeDoc.LeafDoc(HudLayoutEdits.newId(draft), name, HudElementKind.TEXT, style);
    }

    boolean canMoveInto(String sourceId, String targetId) {
        if (draft == null || sourceId == null) {
            return false;
        }
        NodeDoc source = findNode(draft.root(), sourceId);
        NodeDoc target = findNode(draft.root(), targetId);
        if (source == null || !(target instanceof NodeDoc.BoxDoc)) {
            return false;
        }
        if (targetId.equals(sourceId) || HudLayoutEdits.isDescendant(source, targetId)) {
            return false;
        }
        return !hasBackground(source)
                || (!hasBackground(target) && !hasBackgroundAncestor(targetId));
    }

    private static boolean hasBackground(NodeDoc node) {
        if (node.style().background() != null) {
            return true;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                if (hasBackground(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recordHistory(String key) {
        dirty = true;
        history.preset = preset;
        history.record(draft, selectedId, key, System.currentTimeMillis());
    }

    void undo() {
        listener.commitInspectorEdits();
        if (history.canUndo() && draft != null) {
            history.preset = preset;
            restore(history.undo(draft, selectedId));
        }
    }

    void redo() {
        listener.commitInspectorEdits();
        if (history.canRedo() && draft != null) {
            history.preset = preset;
            restore(history.redo(draft, selectedId));
        }
    }

    private void restore(HudEditorHistory.HistoryEntry entry) {
        draft = entry.document();
        preset = entry.preset();
        selectedId = findNode(draft.root(), entry.selectedId()) == null
                ? draft.root().id() : entry.selectedId();
        history.endMerge();
        listener.documentChanged(false);
    }

    void updateValidation() {
        validationErrors = draft == null ? List.of()
                : new HudLayoutValidator().validate(draft).stream()
                        .filter(LayoutIssue::isError).toList();
    }

    boolean hasBackgroundAncestor(String id) {
        return draft != null && hasBackgroundAncestor(draft.root(), id, false);
    }

    static boolean hasBackgroundAncestor(NodeDoc node, String id, boolean ancestorHas) {
        if (node.id().equals(id)) {
            return ancestorHas;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            boolean childHas = ancestorHas || node.style().background() != null;
            for (NodeDoc child : box.children()) {
                if (hasBackgroundAncestor(child, id, childHas)) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean stale() {
        var selected = repository.info(activeLayout.get());
        return selected == null || !selected.uuid().equals(preset.uuid()) || repository.stale(preset.uuid());
    }

    boolean saveDraft() {
        if (draft == null || !dirty) return true;
        if (!validationErrors.isEmpty()) {
            MusicHud.getLogger(HudLayoutEditorView.class).warn(
                    "HUD layout has {} error(s), not saving the draft: {}",
                    validationErrors.size(), validationErrors.getFirst());
            return false;
        }
        if (stale()) return false;
        boolean detached = originalParent != null && !preset.child();
        boolean saved = detached ? repository.saveDetached(preset, originalParent) : repository.save(preset);
        if (!saved) return false;
        dirty = false;
        return true;
    }

    static NodeDoc findNode(NodeDoc node, String id) {
        if (node.id().equals(id)) {
            return node;
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                NodeDoc found = findNode(child, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
