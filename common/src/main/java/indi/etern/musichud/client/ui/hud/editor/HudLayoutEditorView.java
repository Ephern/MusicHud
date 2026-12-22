package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.RectF;
import icyllis.modernui.view.KeyEvent;
import icyllis.modernui.widget.FrameLayout;
import indi.etern.musichud.interfaces.ClientConfig;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.modals.Modal;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.screen.HudPreviewHost;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** Minimal layout editor: floating tree / inspector rails over a live HUD canvas. */
public final class HudLayoutEditorView extends FrameLayout implements HudPreviewHost {
    private final HudScene scene;
    private final Runnable onExit;
    private final HudEditorPanelHost host;
    private final LayoutCanvasOverlay canvas;
    private boolean closing;
    private boolean discard;
    private boolean prompting;
    private boolean snapshotLooping;
    private int primeAttempts;
    private final HudEditorSession session;
    private final HudStructurePanel structure;
    private final HudInspectorPanel inspector;
    private final HudEditorViewport viewport;

    public HudLayoutEditorView(Context context, HudScene scene, Runnable onExit,
                               HudEditorPanelHost host) {
        super(context);
        this.scene = scene;
        this.onExit = onExit;
        this.host = host;

        canvas = new LayoutCanvasOverlay(context);
        session = new HudEditorSession(scene, new EditorListener());
        HudEditorWidgets widgets = new HudEditorWidgets(this);
        structure = new HudStructurePanel(widgets, session, host, this::close,
                () -> confirmInheritanceAction(false), () -> confirmInheritanceAction(true), this::zoomByButton);
        inspector = new HudInspectorPanel(widgets, session, host);
        viewport = new HudEditorViewport(session, scene, canvas, structure.scaleLabel);
        canvas.setSelectionListener(session::select);
        canvas.setViewportListener(new LayoutCanvasOverlay.ViewportListener() {
            @Override
            public void onPan(float dxGui, float dyGui) {
                viewport.panBy(dxGui, dyGui);
            }

            @Override
            public void onZoom(float notches, float anchorXGui, float anchorYGui) {
                viewport.zoomAt(notches, anchorXGui, anchorYGui);
            }
        });
        addView(canvas, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    private void zoomByButton(float factor) {
        viewport.zoomByButton(factor);
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        viewport.layout(host);
    }

    @Override
    public boolean ownsHudPreview() {
        return true;
    }

    @Override
    public RectF previewCanvasGui() {
        return viewport.previewCanvasGui();
    }

    /** Drops the preview immediately; used when the whole screen is going away. */
    public void cancel() {
        release();
    }

    /** Builds the tree and inspector before the first layout so the rails keep one height. */
    public void prime() {
        if (session.released || primeAttempts > 120) {
            return;
        }
        primeAttempts++;
        if (!isAttachedToWindow() || scene.editorSnapshot() == null) {
            post(this::prime);
            return;
        }
        refreshSnapshot();
    }

    private void commitEdits() {
        inspector.commitInspectorEdits();
        var focused = host.structureContainer().findFocus();
        if (focused != null) focused.clearFocus();
    }

    private void confirmInheritanceAction(boolean cleanup) {
        if (closing || prompting) return;
        if (cleanup ? !session.canCleanMissingSettings() : !session.canCopy() && !session.canDetach()) return;
        boolean copy = session.canCopy();
        commitEdits();
        var info = session.repository.info(session.preset.uuid());
        if (info == null) return;
        String action = PresetBrowser.tr(cleanup ? "cleanMissingSettings" : copy ? "COPY" : "detach");
        var message = Modal.text(getContext(), PresetBrowser.tr(cleanup ? "cleanMissingSettingsConfirm" : copy ? "copyConfirm" : "detachConfirm", info.name()),
                Theme.NORMAL_TEXT_COLOR);
        var prompt = Modal.titled(getContext(), action, Modal.scrollable(message),
                new Modal.ActionButton(PresetBrowser.tr("cancel"), (b, modal) -> modal.dismiss()),
                new Modal.ActionButton(action, (b, modal) -> {
                    modal.dismiss();
                    if (closing || session.released) return;
                    if (cleanup) {
                        session.cleanMissingSettings();
                    } else if (!copy) {
                        session.detach();
                    } else if (!session.copyIndependent(PresetBrowser.tr("COPYName", info.name()), id -> {
                        ClientConfig config = ClientConfig.getInstance();
                        config.setActiveLayout(id);
                        config.save();
                    })) {
                        structure.saveError();
                    }
                }));
        prompting = true;
        prompt.setOnDismissListener(() -> {
            prompting = false;
            onPresetsReloaded();
        });
        prompt.show();
    }

    public void onPresetsReloaded() {
        if (closing || session.released || prompting) return;
        structure.updateToolbarSelection();
        if (!session.stale()) return;
        prompting = true;
        var prompt = PresetBrowser.irreversible(getContext(), PresetBrowser.tr("resourceChangedTitle"),
                PresetBrowser.tr("resourceChanged"),
                new Modal.ActionButton(PresetBrowser.tr("back"), (b, modal) -> modal.dismiss()),
                new Modal.ActionButton(PresetBrowser.tr("discardReload"), (b, modal) -> {
                    modal.dismiss();
                    if (session.released || closing) return;
                    discard = true;
                    exit();
                }));
        prompt.setOnDismissListener(() -> prompting = false);
        prompt.show();
    }

    public static boolean isShortcutKey(int keyCode, int modifiers) {
        if (keyCode == KeyEvent.KEY_ESCAPE) {
            return true;
        }
        return (modifiers & KeyEvent.META_SHORTCUT_ON) != 0
                && (modifiers & (KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON)) == 0
                && (keyCode == KeyEvent.KEY_Z || keyCode == KeyEvent.KEY_Y);
    }

    /** Global editor shortcuts, used only while no view in the panel owns focus. */
    public boolean handleKeyShortcut(int keyCode, int modifiers) {
        if (prompting) {
            return false;
        }
        if (keyCode == KeyEvent.KEY_ESCAPE) {
            if (!closing && !session.released) {
                close();
            }
            return true;
        }
        if (closing || session.released || !isShortcutKey(keyCode, modifiers)) {
            return false;
        }
        if (keyCode == KeyEvent.KEY_Z) {
            session.undo();
            return true;
        }
        if (keyCode == KeyEvent.KEY_Y) {
            session.redo();
            return true;
        }
        return false;
    }

    /** Animated exit; {@code onExit} runs once the HUD is back at its configured placement. */
    public void close() {
        if (closing || session.released) {
            return;
        }
        if (session.stale()) {
            onPresetsReloaded();
            return;
        }
        commitEdits();
        if (!session.saveDraft()) {
            structure.saveError();
            return;
        }
        exit();
    }

    private void exit() {
        closing = true;
        RectF exitTarget = viewport.exitTargetRect();
        host.beginEditorExit(discard ? new HudPresetRepository() : session.repository, exitTarget);
        viewport.exit(() -> {
            release();
            onExit.run();
        });
    }

    private void release() {
        if (session.released) {
            return;
        }
        if (discard || session.stale() || !session.saveDraft()) scene.refreshStyle();
        session.released = true;
        viewport.release();
    }

    private void refreshSnapshot() {
        session.snapshot = scene.editorSnapshot();
        if (session.snapshot == null) {
            return;
        }
        session.initializeDraft();
        rebuild();
        // Install transitions after the initial rows have been populated.
        structure.enableTransitions();
        inspector.enableTransitions();
        scheduleSnapshotRefresh();
    }

    private void rebuild() {
        if (session.snapshot != null) {
            canvas.setSnapshot(session.snapshot);
            canvas.setSelectedId(session.selectedId);
        }
        structure.buildTree();
        inspector.updateInspector();
        refreshStatus();
    }

    private void refreshStatus() {
        session.updateValidation();
        structure.showValidation();
        structure.updateHistoryButtons();
    }

    /** Keeps the canvas boxes in sync with the live layout (size changes, transitions). */
    private void scheduleSnapshotRefresh() {
        if (session.released || snapshotLooping) {
            return;
        }
        snapshotLooping = true;
        postOnAnimation(() -> {
            snapshotLooping = false;
            if (session.released) {
                return;
            }
            HudScene.EditorSnapshot current = scene.editorSnapshot();
            if (current != null) {
                session.snapshot = current;
                canvas.setSnapshot(current);
                structure.updateVisibility(current.nodes());
                inspector.updateCurrentState();
            }
            scheduleSnapshotRefresh();
        });
    }

    private final class EditorListener implements HudEditorSession.Listener {
        @Override
        public void commitInspectorEdits() {
            inspector.commitInspectorEdits();
        }

        @Override
        public void selectionChanged() {
            canvas.setSelectedId(session.selectedId);
            structure.updateTreeSelection();
            structure.updateToolbarSelection();
            inspector.updateInspector();
        }

        @Override
        public void refreshInspector() {
            inspector.updateInspector();
        }

        @Override
        public void documentChanged(boolean styleOnly) {
            scene.applyDocument(session.repository, session.draft);
            session.snapshot = scene.editorSnapshot();
            if (!styleOnly) {
                rebuild();
                return;
            }
            // Keep focused inputs intact during live style edits.
            if (session.snapshot != null) {
                canvas.setSnapshot(session.snapshot);
                structure.updateVisibility(session.snapshot.nodes());
            }
            inspector.updateCurrentState();
            inspector.updateInspectorVisibility();
            refreshStatus();
        }
    }
}
