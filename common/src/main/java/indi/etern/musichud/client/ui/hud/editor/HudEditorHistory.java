package indi.etern.musichud.client.ui.hud.editor;

import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutDocument;

import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import java.util.ArrayDeque;
import java.util.Deque;

final class HudEditorHistory {
    private static final long HISTORY_MERGE_MS = 800;
    private static final int HISTORY_LIMIT = 100;
    PresetDraft preset;
    record HistoryEntry(HudLayoutDocument document, String selectedId, PresetDraft preset) {
    }

    private final Deque<HistoryEntry> undoStack = new ArrayDeque<>();
    private final Deque<HistoryEntry> redoStack = new ArrayDeque<>();
    private String lastMergeKey;
    private long lastMergeAt;

    void record(HudLayoutDocument draft, String selectedId, String mergeKey, long now) {
        if (mergeKey != null && mergeKey.equals(lastMergeKey)
                && now - lastMergeAt < HISTORY_MERGE_MS) {
            lastMergeAt = now;
            return;
        }
        lastMergeKey = mergeKey;
        lastMergeAt = now;
        undoStack.push(new HistoryEntry(draft, selectedId, preset));
        if (undoStack.size() > HISTORY_LIMIT) {
            undoStack.removeLast();
        }
        redoStack.clear();
    }

    boolean canUndo() {
        return !undoStack.isEmpty();
    }

    boolean canRedo() {
        return !redoStack.isEmpty();
    }

    HistoryEntry undo(HudLayoutDocument draft, String selectedId) {
        redoStack.push(new HistoryEntry(draft, selectedId, preset));
        return undoStack.pop();
    }

    HistoryEntry redo(HudLayoutDocument draft, String selectedId) {
        undoStack.push(new HistoryEntry(draft, selectedId, preset));
        return redoStack.pop();
    }

    void clear() {
        undoStack.clear();
        redoStack.clear();
        preset = null;
        endMerge();
    }

    void endMerge() {
        lastMergeKey = null;
    }
}
