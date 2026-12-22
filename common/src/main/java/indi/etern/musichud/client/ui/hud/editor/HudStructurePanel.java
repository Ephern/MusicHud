package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ColorEvaluator;
import icyllis.modernui.animation.ValueAnimator;
import indi.etern.musichud.client.ui.components.AnchoredMenu;
import indi.etern.musichud.client.ui.hud.layout.doc.HudElementKind;
import indi.etern.musichud.client.ui.hud.layout.doc.StyleDoc;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.ColorDrawable;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.hud.layout.FlexDirection;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutEdits;
import indi.etern.musichud.client.ui.hud.layout.doc.LayoutIssue;
import indi.etern.musichud.client.ui.hud.layout.doc.NodeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.layouts.FlexWrapLayout;
import indi.etern.musichud.client.ui.layouts.DraggableFlexWrapLayout;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static indi.etern.musichud.client.ui.hud.editor.HudEditorWidgets.*;
import static indi.etern.musichud.client.ui.hud.editor.HudEditorSession.findNode;

final class HudStructurePanel {
    static final int TREE_INDENT_DP = 10;
    private static final int TREE_CONTENT_BOTTOM_DP = 48;
    private static final int TREE_MARGIN_DP = 4;
    private static final float SECONDARY_ICON_ALPHA = 0.5f;
    record TreeRow(String id, int depth, String parentId, int indexInParent,
                           boolean box, int childCount, ImageView icon, LinearLayout row,
                           TextView label, String marginOwnerId) {
    }

    /** One planned tree row before the diff is applied to the live child list. */
    private record RowSpec(String id, int depth, String parentId, int indexInParent, boolean box,
                           int childCount, String marginOwnerId) {
    }

    private final HudEditorWidgets widgets;
    private final HudEditorSession session;
    private final HudEditorPanelHost host;
    private final LinearLayout structureContent;
    private final LinearLayout nameContainer;
    private String displayedPreset;
    private TextView inheritanceLabel;
    private final LinearLayout lockRow;
    private final LinearLayout warning;
    private final View cleanupButton;
    private final View detachButton;
    private final ImageButton undoButton;
    private final ImageButton redoButton;
    private final InsetBackgroundFactory treeActionBackground;
    private final FlexWrapLayout treeToolbar;
    private final Map<String, RowSelection> selections = new HashMap<>();
    private final TextView dragHint;
    private final LinearLayout treeContent;
    private final TextView structureError;
    private final DraggableFlexWrapLayout quickList;
    private final Map<PresetDraft.Key, Tag> tags = new HashMap<>();
    private com.google.gson.JsonArray shownQuick;
    final TextView scaleLabel;
    private final Set<String> hiddenIds = new HashSet<>();
    private final List<TreeRow> treeRows = new ArrayList<>();
    private final Map<String, LinearLayout> rowViews = new HashMap<>();
    private final LayoutTransition treeTransition = editorTransition();

    private final HudTreeDragController drag;

    HudStructurePanel(HudEditorWidgets widgets, HudEditorSession session, HudEditorPanelHost host,
                      Runnable close, Runnable confirmDetach, Runnable cleanup,
                    java.util.function.Consumer<Float> zoom) {
        this.widgets = widgets;
        this.session = session;
        this.host = host;
        Context context = widgets.getContext();
        treeActionBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(0).cornerRadius(widgets.dp(2)).build();
        structureContent = host.structureContainer();
        LinearLayout header = widgets.panelHeader(structureContent, "structure",
                widgets.iconButton("arrow_left", I18n.get(LANG + "back"), v -> widgets.root.post(close)));
        header.addView(widgets.iconButton("minus", I18n.get(LANG + "zoomOut"), SECONDARY_ICON_ALPHA,
                v -> zoom.accept(1f / 1.25f)));
        scaleLabel = new TextView(context);
        scaleLabel.setTextSize(Theme.TEXT_SIZE_NORMAL);
        scaleLabel.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        scaleLabel.setGravity(Gravity.CENTER);
        header.addView(scaleLabel, new LinearLayout.LayoutParams(widgets.dp(52), widgets.dp(32)));
        header.addView(widgets.iconButton("plus", I18n.get(LANG + "zoomIn"), SECONDARY_ICON_ALPHA,
                v -> zoom.accept(1.25f)));

        scaleLabel.setText(String.format(Locale.ROOT, "%.2f×", 1f));
        nameContainer = new LinearLayout(context);
        nameContainer.setOrientation(LinearLayout.VERTICAL);
        structureContent.addView(nameContainer, MATCH_PARENT, WRAP_CONTENT);
        refreshPresetName();
        lockRow = widgets.toolbarRow(structureContent);
        lockRow.addView(widgets.labelView(PresetBrowser.tr("locked")), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        detachButton = widgets.chip(PresetBrowser.tr(session.builtinChild() ? "COPY" : "detach"), confirmDetach);
        lockRow.addView(detachButton);
        warning = new LinearLayout(context);
        warning.setOrientation(LinearLayout.VERTICAL);
        var message = widgets.labelView(PresetBrowser.tr("missingNodes"));
        message.setTextColor(Theme.WARN_TEXT_COLOR);
        warning.addView(message, MATCH_PARENT, WRAP_CONTENT);
        cleanupButton = widgets.chip(PresetBrowser.tr("cleanMissingSettings"), cleanup);
        warning.addView(cleanupButton);
        structureContent.addView(warning, widgets.toolbarRowParams());
        treeToolbar = new FlexWrapLayout(context);
        treeToolbar.setLineGravity(Gravity.CENTER_VERTICAL);
        structureContent.addView(treeToolbar, MATCH_PARENT, WRAP_CONTENT);
        undoButton = addHistoryTool("undo_2", "undo", session::undo);
        redoButton = addHistoryTool("redo_2", "redo", session::redo);
        addToolDivider(treeToolbar);
        addInsertTool("layout_arrow_right", "addRow", v -> session.addBox(FlexDirection.ROW));
        addInsertTool("layout_arrow_down", "addCol", v -> session.addBox(FlexDirection.COLUMN));
        addInsertTool("layers", "addElement", this::showElements);

        dragHint = widgets.labelView(I18n.get(LANG + "dragHint"));
        dragHint.setTextColor(Theme.TERTIARY_TEXT_COLOR);
        dragHint.setPadding(widgets.dp(4), widgets.dp(2), 0, widgets.dp(4));
        structureContent.addView(dragHint, MATCH_PARENT, WRAP_CONTENT);
        updateHistoryButtons();
        updateToolbarSelection();

        treeContent = new LinearLayout(context);
        treeContent.setOrientation(LinearLayout.VERTICAL);
        treeContent.setPadding(0, 0, 0, widgets.dp(TREE_CONTENT_BOTTOM_DP));
        // The bottom padding is drop room: a row dragged past the last element must stay visible.
        treeContent.setClipToPadding(false);
        structureContent.addView(treeContent, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        quickList = new DraggableFlexWrapLayout(context);
        quickList.setScrollHost(host::setPanelDragLocked, host::autoScrollStructure);
        quickList.setOnReorderListener((view, from, to) -> session.moveQuick(from, to));
        structureContent.addView(widgets.category(PresetBrowser.tr("quick")), WRAP_CONTENT, WRAP_CONTENT);
        structureContent.addView(quickList, MATCH_PARENT, WRAP_CONTENT);
        structureError = new TextView(context);
        structureError.setTextSize(Theme.TEXT_SIZE_NORMAL);
        structureError.setTextColor(Theme.ERROR_TEXT_COLOR);
        structureError.setVisibility(View.GONE);
        LinearLayout.LayoutParams errorParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        errorParams.setMargins(0, widgets.dp(6), 0, 0);
        structureContent.addView(structureError, errorParams);

        drag = new HudTreeDragController(widgets, session, host, treeContent, treeRows, treeTransition);
    }

    void enableTransitions() {
        treeContent.setLayoutTransition(treeTransition);
        structureContent.setLayoutTransition(editorTransition());
    }

    private int rowTextColor(String id) {
        if (id.equals(session.selectedId)) {
            return Theme.EMPHASIZE_TEXT_COLOR;
        }
        return hiddenIds.contains(id) ? Theme.TERTIARY_TEXT_COLOR : Theme.SECONDARY_TEXT_COLOR;
    }

    /** Visibility can change between structural edits, including through an ancestor. */
    void updateVisibility(List<HudScene.EditorNode> nodes) {
        boolean changed = false;
        for (HudScene.EditorNode node : nodes) {
            changed |= node.visible() ? hiddenIds.remove(node.id()) : hiddenIds.add(node.id());
        }
        if (changed) {
            updateTreeSelection();
        }
    }

    private LinearLayout createActions() {
        var actions = new LinearLayout(widgets.getContext());
        actions.setGravity(Gravity.CENTER_VERTICAL);
        // Fit inside the 20dp row after its 2dp top and bottom padding.
        int size = widgets.dp(16);
        actions.addView(treeAction("layout_arrow_right", "wrapRow",
                v -> session.wrapSelection(FlexDirection.ROW)), size, size);
        actions.addView(treeAction("layout_arrow_down", "wrapCol",
                v -> session.wrapSelection(FlexDirection.COLUMN)), size, size);
        addToolDivider(actions);
        actions.addView(treeAction("trash_2", "delete", v -> session.deleteSelection()), size, size);
        return actions;
    }

    // Keep the outgoing buttons on their own row until the crossfade finishes.
    private final class RowSelection {
        private TextView label;
        private LinearLayout actions;
        private ValueAnimator animation;
        private int color;
        private int targetColor;
        private boolean selected;

        void update(TreeRow row) {
            int nextColor = rowTextColor(row.id());
            boolean show = !session.locked() && row.depth() > 0 && row.id().equals(session.selectedId);
            if (label == null) color = nextColor;
            label = row.label();
            label.setTextColor(color);
            if (show && actions == null) {
                actions = createActions();
                actions.setAlpha(0f);
            }
            if (actions != null && actions.getParent() == null) {
                row.row().addView(actions, WRAP_CONTENT, WRAP_CONTENT);
            }
            if (targetColor == nextColor && selected == show) return;
            cancel();
            targetColor = nextColor;
            selected = show;
            if (actions != null) {
                for (int i = 0; i < actions.getChildCount(); i++) {
                    actions.getChildAt(i).setEnabled(show);
                }
            }
            int startColor = color;
            float startAlpha = actions == null ? 0f : actions.getAlpha();
            float endAlpha = show ? 1f : 0f;
            if (startColor == nextColor && startAlpha == endAlpha && (show || actions == null)) return;
            animation = ValueAnimator.ofFloat(0f, 1f);
            animation.setDuration(140);
            animation.addUpdateListener(a -> {
                float t = a.getAnimatedFraction();
                color = ColorEvaluator.evaluate(t, startColor, nextColor);
                label.setTextColor(color);
                if (actions != null) {
                    actions.setAlpha(startAlpha + (endAlpha - startAlpha) * t);
                    if (!show && t >= 1f) {
                        row.row().removeView(actions);
                        actions = null;
                    }
                }
            });
            animation.start();
        }

        void cancel() {
            if (animation != null) animation.cancel();
            animation = null;
        }
    }

    void updateTreeSelection() {
        for (TreeRow row : treeRows) {
            if (row.label() == null) continue;
            selections.computeIfAbsent(row.id(), ignored -> new RowSelection()).update(row);
            if (row.icon() != null) {
                row.icon().setImageAlpha(hiddenIds.contains(row.id()) ? 0.45f : 1f);
            }
        }
    }

    private void refreshPresetName() {
        if (session.preset.uuid().equals(displayedPreset)) return;
        displayedPreset = session.preset.uuid();
        nameContainer.removeAllViews();
        inheritanceLabel = PresetBrowser.nameRow(nameContainer, session.repository, displayedPreset, null);
    }

    void buildTree() {
        shownQuick = null;
        refreshPresetName();
        hiddenIds.clear();
        updateToolbarSelection();
        if (session.snapshot == null) {
            treeContent.removeAllViews();
            treeRows.clear();
            rowViews.clear();
            selections.values().forEach(RowSelection::cancel);
            selections.clear();
            return;
        }
        treeRows.clear();
        updateVisibility(session.snapshot.nodes());
        List<RowSpec> specs = buildRowSpecs(session.snapshot.nodes());
        Set<String> live = new HashSet<>();
        for (RowSpec spec : specs) {
            live.add(rowKey(spec));
        }
        selections.entrySet().removeIf(entry -> {
            if (live.contains("n:" + entry.getKey())) return false;
            entry.getValue().cancel();
            return true;
        });
        var stale = rowViews.entrySet().iterator();
        while (stale.hasNext()) {
            var entry = stale.next();
            if (!live.contains(entry.getKey())) {
                treeContent.removeView(entry.getValue());
                stale.remove();
            }
        }
        for (RowSpec spec : specs) {
            treeRows.add(configureTreeRow(spec));
        }
        updateTreeSelection();
        // Keep existing row views (so LayoutTransition can animate bounds) and only move/insert
        // the ones whose position changed.
        for (int i = 0; i < treeRows.size(); i++) {
            LinearLayout row = treeRows.get(i).row();
            if (row.getParent() == treeContent && treeContent.indexOfChild(row) == i) {
                continue;
            }
            if (row.getParent() == treeContent) {
                treeContent.removeView(row);
            }
            treeContent.addView(row, Math.min(i, treeContent.getChildCount()));
        }
        while (treeContent.getChildCount() > treeRows.size()) {
            treeContent.removeViewAt(treeContent.getChildCount() - 1);
        }
        drag.settleAfterRebuild();
        host.invalidateRails();
    }

    /**
     * Document rows plus one margin strip per non-root box after its whole subtree. Strips at a
     * shared end are ordered innermost first, so each one is one outdent level.
     */
    private List<RowSpec> buildRowSpecs(List<HudScene.EditorNode> nodes) {
        int size = nodes.size();
        List<List<HudScene.EditorNode>> marginsByEnd = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            marginsByEnd.add(null);
        }
        for (int i = 0; i < size; i++) {
            HudScene.EditorNode node = nodes.get(i);
            if (node.depth() == 0) {
                continue;
            }
            NodeDoc doc = session.draft == null ? null : findNode(session.draft.root(), node.id());
            if (!(doc instanceof NodeDoc.BoxDoc)) {
                continue;
            }
            int end = i;
            while (end + 1 < size && nodes.get(end + 1).depth() > node.depth()) {
                end++;
            }
            List<HudScene.EditorNode> list = marginsByEnd.get(end);
            if (list == null) {
                list = new ArrayList<>();
                marginsByEnd.set(end, list);
            }
            list.add(node);
        }
        List<RowSpec> specs = new ArrayList<>(size * 2);
        for (int i = 0; i < size; i++) {
            HudScene.EditorNode node = nodes.get(i);
            NodeDoc doc = session.draft == null ? null : findNode(session.draft.root(), node.id());
            String parentId = doc == null ? null : HudLayoutEdits.parentOf(session.draft, node.id());
            int indexInParent = doc == null ? -1 : HudLayoutEdits.indexOf(session.draft, node.id());
            boolean box = doc instanceof NodeDoc.BoxDoc;
            int childCount = box ? ((NodeDoc.BoxDoc) doc).children().size() : 0;
            specs.add(new RowSpec(node.id(), node.depth(), parentId, indexInParent, box,
                    childCount, null));
            List<HudScene.EditorNode> endings = marginsByEnd.get(i);
            if (endings == null) {
                continue;
            }
            endings.sort((a, b) -> Integer.compare(b.depth(), a.depth()));
            for (HudScene.EditorNode owner : endings) {
                String ownerParent = session.draft == null ? null
                        : HudLayoutEdits.parentOf(session.draft, owner.id());
                int ownerIndex = session.draft == null ? -1 : HudLayoutEdits.indexOf(session.draft, owner.id());
                specs.add(new RowSpec("::margin::" + owner.id(), owner.depth(), ownerParent,
                        ownerIndex + 1, false, 0, owner.id()));
            }
        }
        return specs;
    }

    private static String rowKey(RowSpec spec) {
        return (spec.marginOwnerId() == null ? "n:" : "m:") + spec.id();
    }

    private TreeRow configureTreeRow(RowSpec spec) {
        String key = rowKey(spec);
        LinearLayout row = rowViews.get(key);
        if (row == null) {
            row = new LinearLayout(widgets.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            rowViews.put(key, row);
        }
        row.setOnClickListener(null);
        row.setOnTouchListener(null);
        row.removeAllViews();
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) row.getLayoutParams();
        if (spec.marginOwnerId() != null) {
            row.setMinimumHeight(0);
            row.setPadding(0, 0, 0, 0);
            row.setAlpha(1f);
            params.height = widgets.dp(TREE_MARGIN_DP);
            row.setLayoutParams(params);
            return new TreeRow(spec.id(), spec.depth(), spec.parentId(), spec.indexInParent(),
                    false, 0, null, row, null, spec.marginOwnerId());
        }
        row.setMinimumHeight(widgets.dp(20));
        row.setPadding(widgets.dp(4 + spec.depth() * TREE_INDENT_DP), widgets.dp(2), widgets.dp(4), widgets.dp(2));
        row.setAlpha(1f);
        params.height = WRAP_CONTENT;
        row.setLayoutParams(params);

        String iconPath = iconFor(spec.id());
        var icon = iconPath == null ? null : ImageUtils.getIconDrawable(widgets.getContext(), iconPath, widgets.dp(14));
        ImageView iconView = null;
        if (icon != null) {
            iconView = new ImageView(widgets.getContext());
            iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iconView.setImageDrawable(icon);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(widgets.dp(14), widgets.dp(14));
            iconParams.setMargins(0, 0, widgets.dp(6), 0);
            row.addView(iconView, iconParams);
        }
        TextView label = new TextView(widgets.getContext());
        NodeDoc doc = findNode(session.draft.root(), spec.id());
        label.setText(doc == null ? spec.id() : doc.name());
        label.setSingleLine(true);
        label.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
        label.setTextSize(Theme.TEXT_SIZE_NORMAL);
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        if (spec.depth() == 0 || session.locked()) {
            // Root cannot be reordered, so it only supports selection.
            row.setOnClickListener(v -> session.select(spec.id()));
        } else {
            row.setOnTouchListener(drag.listenerFor(spec.id()));
        }
        return new TreeRow(spec.id(), spec.depth(), spec.parentId(), spec.indexInParent(),
                spec.box(), spec.childCount(), iconView, row, label, null);
    }

    /** Tree icon of one node; {@code null} when the node is not in the session.draft (should not happen). */
    private String iconFor(String id) {
        NodeDoc node = session.draft == null ? null : findNode(session.draft.root(), id);
        if (node instanceof NodeDoc.BoxDoc box) {
            if (box.children().size() <= 1) {
                return ICON_DIR + "square.png";
            }
            return ICON_DIR + (box.direction() == FlexDirection.ROW
                    ? "layout_arrow_right.png" : "layout_arrow_down.png");
        }
        return node instanceof NodeDoc.LeafDoc leaf ? elementIcon(leaf.kind()) : null;
    }

    private static String elementIcon(HudElementKind kind) {
        return ICON_DIR + switch (kind) {
            case COVER -> "images.png";
            case HEAD -> "square_user_round.png";
            case STATUS -> "badge.png";
            case LYRICS -> "captions.png";
            case PROGRESS -> "line_dot_left_horizontal.png";
            case TEXT -> "type.png";
        };
    }

    private static CharSequence elementLabel(HudElementKind kind) {
        String name = kind.isText() ? I18n.get(LANG + "addText") : PresetBrowser.tr("node." + kind.id());
        Image icon = ImageUtils.getImageFromResource(elementIcon(kind));
        if (icon == null) return name;
        var label = new SpannableString("  " + name);
        label.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private ImageButton treeAction(String iconName, String key, View.OnClickListener action) {
        var button = new ImageButton(widgets.getContext());
        treeActionBackground.applyBackgroundTo(button);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageDrawable(ImageUtils.getIconDrawable(widgets.getContext(), ICON_DIR + iconName + ".png", widgets.dp(13)));
        button.setOnClickListener(action);
        Tooltip.attach(button, I18n.get(LANG + key));
        return button;
    }

    private ImageButton addHistoryTool(String iconName, String key, Runnable action) {
        var button = widgets.iconButton(iconName, I18n.get(LANG + key), v -> action.run());
        treeToolbar.addView(button, widgets.dp(30), widgets.dp(30));
        return button;
    }

    private void addInsertTool(String iconName, String key, View.OnClickListener action) {
        LinearLayout button = new LinearLayout(widgets.getContext());
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER);
        widgets.ghostBackground.applyBackgroundTo(button);
        button.setOnClickListener(action);
        addToolIcon(button, "plus", 12, SECONDARY_ICON_ALPHA);
        addToolIcon(button, iconName, 14, 1f);
        Tooltip.attach(button, I18n.get(LANG + key));
        treeToolbar.addView(button, new LinearLayout.LayoutParams(WRAP_CONTENT, widgets.dp(30)));
    }

    private void addToolIcon(LinearLayout button, String name, int sizeDp, float alpha) {
        int size = widgets.dp(sizeDp);
        var icon = ImageUtils.getIconDrawable(widgets.getContext(), ICON_DIR + name + ".png", size, alpha);
        if (icon == null) return;
        ImageView image = new ImageView(widgets.getContext());
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        image.setImageDrawable(icon);
        button.addView(image, new LinearLayout.LayoutParams(size, size));
    }

    private void addToolDivider(icyllis.modernui.view.ViewGroup parent) {
        View divider = new View(widgets.getContext());
        // FlexWrapLayout measures height unconstrained during packing.
        divider.setMinimumHeight(widgets.dp(16));
        divider.setBackground(new ColorDrawable(Theme.TERTIARY_TEXT_COLOR));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(widgets.dp(1), widgets.dp(16));
        params.setMargins(widgets.dp(4), 0, widgets.dp(4), 0);
        parent.addView(divider, params);
    }

    void updateToolbarSelection() {
        boolean selected = session.draft != null && session.selectedId != null && findNode(session.draft.root(), session.selectedId) != null;
        treeToolbar.setVisibility(selected ? View.VISIBLE : View.GONE);
        int inherited = session.locked() ? View.VISIBLE : View.GONE;
        if (inheritanceLabel != null) inheritanceLabel.setVisibility(inherited);
        boolean missing = session.preset.unmatchedReferences();
        warning.setVisibility(missing ? View.VISIBLE : View.GONE);
        cleanupButton.setEnabled(session.canCleanMissingSettings());
        lockRow.setVisibility(missing ? View.GONE : inherited);
        detachButton.setVisibility(session.canDetach() || session.canCopy() ? View.VISIBLE : View.GONE);
        // Undo and redo remain available on both sides of a detach.
        for (int i = 2; i < treeToolbar.getChildCount(); i++) {
            treeToolbar.getChildAt(i).setVisibility(session.locked() ? View.GONE : View.VISIBLE);
        }
        dragHint.setVisibility(selected && !session.locked() ? View.VISIBLE : View.GONE);
    }

    private static void setToolEnabled(ImageButton button, boolean enabled) {
        button.setEnabled(enabled);
        button.setImageAlpha(enabled ? 1f : 0.32f);
    }

    private void showElements(View anchor) {
        if (session.locked() || session.draft == null) return;
        var menu = new AnchoredMenu(anchor);
        menu.item(elementLabel(HudElementKind.TEXT), () -> session.applyEdit(session.insertAtSelection(session.newText())));
        for (var kind : HudElementKind.values()) {
            if (kind.isText() || HudLayoutEdits.containsKind(session.draft.root(), kind)) continue;
            menu.item(elementLabel(kind), () -> {
                if (session.locked() || session.draft == null || HudLayoutEdits.containsKind(session.draft.root(), kind)) return;
                var leaf = session.draft.unused().stream().filter(item -> item.kind() == kind)
                        .findFirst().orElseGet(() -> new NodeDoc.LeafDoc(HudLayoutEdits.newId(session.draft), kind.id(), kind, StyleDoc.EMPTY));
                session.restoreUnused(leaf);
            });
        }
        menu.show();
    }

    private final class Tag extends LinearLayout {
        final PresetDraft.Key key;
        final TextView label;
        final View remove;

        Tag(PresetDraft.Key key, String caption) {
            super(widgets.getContext());
            this.key = key;
            label = widgets.labelView(caption);
            setOnClickListener(v -> {
                String id = key.node().isEmpty() ? session.draft.root().id() : key.node();
                if (findNode(session.draft.root(), id) != null) session.select(id);
            });
            setOnTouchListener(quickList::onChildTouch);
            remove = widgets.iconButton("x", InspectorControls.title("unpin"), SECONDARY_ICON_ALPHA, v -> {
                session.togglePin(key);
                session.refreshPins();
            });
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(8), 0, 0, 0);
            ShapeDrawable background = new ShapeDrawable();
            background.setCornerRadius(dp(6));
            background.setColor(0x14FFFFFF);
            setBackground(background);
            label.setSingleLine(true);
            label.setMaxWidth(dp(240));
            label.setEllipsize(icyllis.modernui.text.TextUtils.TruncateAt.END);
            var textParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1f);
            textParams.setMargins(0, 0, dp(12), 0);
            addView(label, textParams);
            addView(remove, dp(24), dp(24));
        }
    }

    private void refreshQuick() {
        if (session.draft == null) return;
        var entries = session.preset.quick();
        if (entries.equals(shownQuick)) return;
        quickList.cancelDrag();
        shownQuick = entries;
        List<Tag> ordered = new ArrayList<>();
        Set<PresetDraft.Key> live = new HashSet<>();
        for (var item : entries) {
            var entry = item.getAsJsonObject();
            var key = PresetDraft.Key.of(entry);
            live.add(key);
            String caption = QuickControls.label(session.preset, key, entry);
            Tag tag = tags.get(key);
            if (tag == null) {
                // Re-adding a fading child lets FlexWrapLayout cancel its removal.
                for (int i = 0; i < quickList.getChildCount(); i++) {
                    if (quickList.getChildAt(i) instanceof Tag previous && previous.key.equals(key)) {
                        tag = previous;
                        break;
                    }
                }
                if (tag == null) tag = new Tag(key, caption);
                tag.setEnabled(true);
                tag.remove.setEnabled(true);
                var params = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
                params.setMargins(0, widgets.dp(4), widgets.dp(4), 0);
                quickList.addView(tag, params);
                tags.put(key, tag);
            }
            if (!caption.contentEquals(tag.label.getText())) tag.label.setText(caption);
            ordered.add(tag);
        }
        tags.entrySet().removeIf(item -> {
            if (live.contains(item.getKey())) return false;
            Tag tag = item.getValue();
            tag.setEnabled(false);
            tag.remove.setEnabled(false);
            quickList.removeView(tag);
            return true;
        });
        quickList.setChildOrder(ordered);
    }

    void updateHistoryButtons() {
        refreshQuick();
        setToolEnabled(undoButton, session.history.canUndo());
        setToolEnabled(redoButton, session.history.canRedo());
    }

    void saveError() {
        structureError.setText(PresetBrowser.tr("error"));
        structureError.setVisibility(View.VISIBLE);
    }

    void showValidation() {
        if (session.validationErrors.isEmpty()) {
            structureError.setVisibility(View.GONE);
            return;
        }
        LayoutIssue first = session.validationErrors.getFirst();
        structureError.setText(I18n.get(LANG + "invalid") + "\n" + first.path() + ": " + first.message());
        structureError.setVisibility(View.VISIBLE);
    }
}
