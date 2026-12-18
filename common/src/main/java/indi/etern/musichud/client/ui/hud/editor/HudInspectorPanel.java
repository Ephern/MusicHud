package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.hud.layout.doc.HudElementKind;
import indi.etern.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.etern.musichud.client.ui.hud.scene.HudScene;

import java.util.ArrayList;
import java.util.List;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static indi.etern.musichud.client.ui.hud.editor.InspectorControls.title;
import static indi.etern.musichud.client.ui.hud.editor.HudEditorWidgets.*;
import static indi.etern.musichud.client.ui.hud.editor.HudEditorSession.findNode;
import static indi.etern.musichud.client.ui.hud.editor.HudInspectorFields.trim;

final class HudInspectorPanel {
    static final java.util.function.Predicate<InspectorTarget> SHOW_ALWAYS = target -> true;
    static final java.util.function.Predicate<InspectorTarget> SHOW_BOX =
            InspectorTarget::box;
    static final java.util.function.Predicate<InspectorTarget> SHOW_TEXT =
            InspectorTarget::text;
    static final java.util.function.Predicate<InspectorTarget> SHOW_FONT =
            target -> target.text() || target.lyrics();
    static final java.util.function.Predicate<InspectorTarget> SHOW_LYRICS =
            InspectorTarget::lyrics;
    static final java.util.function.Predicate<InspectorTarget> SHOW_BACKGROUND =
            target -> target.box() && target.backgroundAllowed();
    static final java.util.function.Predicate<InspectorTarget> SHOW_BACKGROUND_PARAMS =
            InspectorTarget::backgroundOn;

    /** What the inspected node allows; drives which of the persistent fields are visible. */
    record InspectorTarget(boolean box, HudElementKind kind,
                                   boolean backgroundAllowed, boolean backgroundOn) {
        boolean text() {
            return !box && kind != null && kind.isText();
        }

        boolean lyrics() {
            return !box && kind == HudElementKind.LYRICS;
        }
    }

    private record InspectorRow(View view,
                                java.util.function.Predicate<InspectorTarget> visible,
                                Runnable refresh) {
    }

    private static final class InspectorSection {
        final TextView header;
        final java.util.function.Predicate<InspectorTarget> visible;
        final List<InspectorRow> rows = new ArrayList<>();

        InspectorSection(TextView header,
                         java.util.function.Predicate<InspectorTarget> visible) {
            this.header = header;
            this.visible = visible;
        }
    }

    private final HudEditorWidgets widgets;
    private final HudEditorSession session;
    private final HudEditorPanelHost host;
    final LinearLayout inspectorContent;
    TextView currentStateView;
    TextView measuredWidthLabel;
    TextView measuredHeightLabel;
    private int lastWidthTenths = -1;
    private int lastHeightTenths = -1;
    private final List<InspectorRow> inspectorHeadRows = new ArrayList<>();
    private final List<InspectorSection> inspectorSections = new ArrayList<>();
    private InspectorSection currentSection;
    private boolean inspectorBuilt;
    boolean inspectorUpdating;
    String inspectorIdBound;

    private final HudInspectorFields fields;

    HudInspectorPanel(HudEditorWidgets widgets, HudEditorSession session, HudEditorPanelHost host) {
        this.widgets = widgets;
        this.session = session;
        this.host = host;
        inspectorContent = host.inspectorContainer();
        widgets.panelHeader(inspectorContent, "inspector", null);
        fields = new HudInspectorFields(this, widgets, session);
    }

    void enableTransitions() {
        inspectorContent.setLayoutTransition(editorTransition());
    }

    void commitInspectorEdits() {
        if (inspectorContent == null) {
            return;
        }
        View focused = inspectorContent.findFocus();
        if (focused != null) {
            focused.clearFocus();
        }
    }

    /** Builds the full inspector once; per-selection updates only toggle visibility and values. */
    private void ensureInspectorForm() {
        if (inspectorBuilt) {
            return;
        }
        inspectorBuilt = true;
        fields.build();
    }

    void updateInspector() {
        if (session.snapshot == null) {
            return;
        }
        ensureInspectorForm();
        NodeDoc node = findNode(session.draft.root(), session.selectedId);
        if (node == null) {
            return;
        }
        InspectorTarget target = inspectorTarget(node);
        inspectorUpdating = true;
        try {
            applyInspectorRows(inspectorHeadRows, target, true);
            for (InspectorSection section : inspectorSections) {
                boolean allowed = section.visible.test(target);
                boolean any = applyInspectorRows(section.rows, target, allowed);
                section.header.setVisibility(any ? View.VISIBLE : View.GONE);
            }
        } finally {
            inspectorUpdating = false;
        }
        updateCurrentState();
        host.invalidateRails();
    }

    /** Visibility-only pass used while a text field is being typed; values must not be rewritten. */
    void updateInspectorVisibility() {
        if (!inspectorBuilt) {
            return;
        }
        NodeDoc node = session.draft == null ? null : findNode(session.draft.root(), session.selectedId);
        if (node == null) {
            return;
        }
        InspectorTarget target = inspectorTarget(node);
        for (InspectorRow row : inspectorHeadRows) {
            row.view().setVisibility(row.visible().test(target) ? View.VISIBLE : View.GONE);
        }
        for (InspectorSection section : inspectorSections) {
            boolean allowed = section.visible.test(target);
            boolean any = false;
            for (InspectorRow row : section.rows) {
                boolean visible = allowed && row.visible().test(target);
                row.view().setVisibility(visible ? View.VISIBLE : View.GONE);
                any |= visible;
            }
            section.header.setVisibility(any ? View.VISIBLE : View.GONE);
        }
        host.invalidateRails();
    }

    private boolean applyInspectorRows(List<InspectorRow> rows, InspectorTarget target,
                                       boolean allowed) {
        boolean any = false;
        for (InspectorRow row : rows) {
            boolean visible = allowed && row.visible().test(target);
            row.view().setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) {
                any = true;
                row.refresh().run();
            }
        }
        return any;
    }

    InspectorTarget inspectorTarget(NodeDoc node) {
        boolean box = node instanceof NodeDoc.BoxDoc;
        HudElementKind kind = node instanceof NodeDoc.LeafDoc leaf ? leaf.kind() : null;
        return new InspectorTarget(box, kind,
                box && !session.hasBackgroundAncestor(node.id()),
                session.currentStyle().background() != null);
    }

    void addSection(String label,
                            java.util.function.Predicate<InspectorTarget> visible) {
        TextView view = widgets.category(title(label));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, widgets.dp(2), 0, 0);
        inspectorContent.addView(view, params);
        currentSection = new InspectorSection(view, visible);
        inspectorSections.add(currentSection);
    }

    void registerInspectorRow(View row, LinearLayout.LayoutParams params,
                                      java.util.function.Predicate<InspectorTarget> visible,
                                      Runnable refresh) {
        InspectorRow entry = new InspectorRow(row, visible, fields.bindPin(row, refresh));
        if (currentSection != null) {
            currentSection.rows.add(entry);
        } else {
            inspectorHeadRows.add(entry);
        }
        inspectorContent.addView(row, params);
    }

    void updateCurrentState() {
        if (currentStateView == null) {
            return;
        }
        HudScene.EditorNode node = currentEditorNode();
        boolean visible = node != null && node.visible();
        String text;
        if (visible) {
            text = title("shown");
        } else if (!session.currentStyle().bool("visible", true)) {
            text = title("hidden");
        } else {
            String visibleWhen = session.currentStyle().text("visibleWhen");
            if (visibleWhen != null && !visibleWhen.isBlank()) {
                text = title("condition");
            } else {
                text = title("ancestor");
            }
        }
        if (measuredWidthLabel != null && measuredHeightLabel != null && session.draft != null) {
            float scale = session.draft.scale() * session.appliedMultiplier;
            int width = node == null || scale <= 0 ? 0 : Math.round(node.width() / scale * 10f);
            int height = node == null || scale <= 0 ? 0 : Math.round(node.height() / scale * 10f);
            if (lastWidthTenths != width) {
                measuredWidthLabel.setText(width <= 0 ? "" : trim(width / 10f) + "du");
                lastWidthTenths = width;
            }
            if (lastHeightTenths != height) {
                measuredHeightLabel.setText(height <= 0 ? "" : trim(height / 10f) + "du");
                lastHeightTenths = height;
            }
        }
        if (!text.contentEquals(currentStateView.getText())) {
            currentStateView.setText(text);
        }
        currentStateView.setTextColor(visible ? Theme.NORMAL_TEXT_COLOR : Theme.TERTIARY_TEXT_COLOR);
    }

    private HudScene.EditorNode currentEditorNode() {
        if (session.snapshot == null || session.selectedId == null) {
            return null;
        }
        for (HudScene.EditorNode node : session.snapshot.nodes()) {
            if (node.id().equals(session.selectedId)) {
                return node;
            }
        }
        return null;
    }
}
