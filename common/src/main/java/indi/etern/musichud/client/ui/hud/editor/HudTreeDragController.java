package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewParent;
import icyllis.modernui.widget.LinearLayout;
import indi.etern.musichud.client.ui.hud.layout.doc.HudLayoutEdits;
import indi.etern.musichud.client.utils.ui.SpringInterpolator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static indi.etern.musichud.client.ui.hud.editor.HudStructurePanel.TreeRow;
import static indi.etern.musichud.client.ui.hud.editor.HudStructurePanel.TREE_INDENT_DP;

final class HudTreeDragController {
    private static final int TREE_DRAG_SLOP_DP = 4;
    private static final int TREE_EDGE_DP = 4;
    private static final long TREE_SHIFT_MS = 180L;
    private static final long TREE_SETTLE_MS = 260L;
    private static final SpringInterpolator TREE_SHIFT_SPRING =
            new SpringInterpolator(0.22f, 0.9f, 0f, TREE_SHIFT_MS / 1000f);
    private static final SpringInterpolator TREE_SETTLE_SPRING =
            new SpringInterpolator(0.32f, 0.9f, 0f, TREE_SETTLE_MS / 1000f);

    private record RowGeometry(float top, float left, float height) {
    }

    enum DropZone {
        BEFORE, INTO, AFTER
    }

    private static final class TreeDrag {
        final TreeRow dragged;
        final int startFlat;
        /** Last flat row of the dragged subtree, so the block moves as one unit. */
        final int endFlat;
        final float blockHeight;
        /** Pointer position in content coordinates when the drag started. */
        final float startContentY;
        /** Raw Y of the tree content top; shifts when the rail auto-scrolls. */
        float contentTopRaw;
        TreeRow hover;
        DropZone zone = DropZone.BEFORE;
        String parentId;
        int index = -1;
        int targetDepth;

        TreeDrag(TreeRow dragged, int startFlat, int endFlat, float contentTopRaw,
                 float blockHeight, float startContentY) {
            this.dragged = dragged;
            this.startFlat = startFlat;
            this.endFlat = endFlat;
            this.contentTopRaw = contentTopRaw;
            this.blockHeight = blockHeight;
            this.startContentY = startContentY;
            this.targetDepth = dragged.depth();
        }
    }

    private final HudEditorWidgets widgets;
    private final HudEditorSession session;
    private final HudEditorPanelHost host;
    private final List<ObjectAnimator> treeShiftAnimators = new ArrayList<>();
    private int treeTransitionGeneration;
    private Map<String, RowGeometry> pendingSettle;
    private AnimatorSet treeSettleAnimator;
    private TreeDrag activeDrag;
    private boolean dragScrollLooping;
    private float dragRawY;

    private final LinearLayout treeContent;
    private final List<TreeRow> treeRows;
    private final LayoutTransition treeTransition;

    HudTreeDragController(HudEditorWidgets widgets, HudEditorSession session, HudEditorPanelHost host,
                          LinearLayout treeContent, List<TreeRow> treeRows, LayoutTransition treeTransition) {
        this.widgets = widgets;
        this.session = session;
        this.host = host;
        this.treeContent = treeContent;
        this.treeRows = treeRows;
        this.treeTransition = treeTransition;
    }

    void settleAfterRebuild() {
        Map<String, RowGeometry> settle = pendingSettle;
        if (settle != null) {
            pendingSettle = null;
            settleRows(settle);
        }
    }

    private TreeRow findTreeRow(String id) {
        for (TreeRow row : treeRows) {
            if (row.id().equals(id)) {
                return row;
            }
        }
        return null;
    }

    private static String geometryKey(TreeRow row) {
        return (row.marginOwnerId() == null ? "n:" : "m:") + row.id();
    }

    private Map<String, RowGeometry> snapshotTreeRows() {
        Map<String, RowGeometry> result = new HashMap<>();
        for (TreeRow row : treeRows) {
            result.put(geometryKey(row), new RowGeometry(
                    row.row().getTop() + row.row().getTranslationY() * 2f,
                    row.row().getPaddingLeft() + row.row().getTranslationX() * 2f,
                    Math.max(1f, row.row().getHeight())));
        }
        return result;
    }

    /**
     * Springs every row from its pre-drop visual position (and indent) to the rebuilt slot. New
     * tops are accumulated from the captured heights: a rebuilt tree has no layout positions yet.
     */
    private void settleRows(Map<String, RowGeometry> previous) {
        if (previous == null || previous.isEmpty()) {
            return;
        }
        cancelTreeAnimations();
        List<Animator> animators = new ArrayList<>();
        float top = 0f;
        float fallbackHeight = 1f;
        for (TreeRow row : treeRows) {
            RowGeometry old = previous.get(geometryKey(row));
            if (old == null) {
                top += fallbackHeight;
                continue;
            }
            fallbackHeight = old.height();
            float dy = old.top() - top;
            float dx = old.left() - row.row().getPaddingLeft();
            if (Math.abs(dy) < 0.5f && Math.abs(dx) < 0.5f) {
                top += old.height();
                continue;
            }
            row.row().setTranslationY(dy * 0.5f);
            row.row().setTranslationX(dx * 0.5f);
            ObjectAnimator ty = ObjectAnimator.ofFloat(row.row(), View.TRANSLATION_Y,
                    dy * 0.5f, 0f);
            ty.setDuration(TREE_SETTLE_MS);
            ty.setInterpolator(TREE_SETTLE_SPRING);
            ObjectAnimator tx = ObjectAnimator.ofFloat(row.row(), View.TRANSLATION_X,
                    dx * 0.5f, 0f);
            tx.setDuration(TREE_SETTLE_MS);
            tx.setInterpolator(TREE_SETTLE_SPRING);
            animators.add(ty);
            animators.add(tx);
            top += old.height();
        }
        if (!animators.isEmpty()) {
            AnimatorSet set = new AnimatorSet();
            set.playTogether(animators);
            treeSettleAnimator = set;
            set.start();
        }
    }

    private void resetRowTransforms() {
        for (TreeRow row : treeRows) {
            row.row().setTranslationY(0f);
            row.row().setTranslationX(0f);
            row.row().setAlpha(1f);
            row.row().setTranslationZ(0f);
        }
    }

    private void cancelTreeAnimations() {
        cancelShiftAnimations();
        if (treeSettleAnimator != null) {
            treeSettleAnimator.cancel();
            treeSettleAnimator = null;
        }
    }

    private void cancelShiftAnimations() {
        for (ObjectAnimator animator : treeShiftAnimators) {
            animator.cancel();
        }
        treeShiftAnimators.clear();
    }

    private void updateDropTarget(TreeDrag drag, float contentY) {
        if (session.draft == null) {
            return;
        }
        float holeTop = drag.dragged.row().getTop();
        float probeY;
        if (drag.endFlat > drag.startFlat) {
            // A subtree leads with its near edge, so the feedback does not depend on its height.
            float dy = contentY - drag.startContentY;
            if (dy > 0f) {
                probeY = holeTop + drag.blockHeight + dy;
            } else if (dy < 0f) {
                probeY = holeTop + dy;
            } else {
                clearDropTarget(drag);
                return;
            }
        } else {
            if (contentY >= holeTop && contentY < holeTop + drag.blockHeight) {
                // The pointer is still inside the block's own slot: no drop, so a jitter release is a no-op.
                clearDropTarget(drag);
                return;
            }
            probeY = contentY;
        }
        List<TreeRow> visible = new ArrayList<>();
        TreeRow target = null;
        int targetIndex = -1;
        float fraction = 0f;
        for (int i = 0; i < treeRows.size(); i++) {
            if (inDraggedBlock(drag, i)) {
                continue;
            }
            TreeRow row = treeRows.get(i);
            int top = row.row().getTop();
            int height = Math.max(1, row.row().getHeight());
            if (target == null && probeY >= top && probeY < top + height) {
                target = row;
                targetIndex = visible.size();
                fraction = (probeY - top) / height;
            }
            visible.add(row);
        }
        if (visible.isEmpty()) {
            clearDropTarget(drag);
            return;
        }
        if (target == null) {
            TreeRow first = visible.getFirst();
            TreeRow last = visible.getLast();
            if (probeY < first.row().getTop()) {
                target = first;
                targetIndex = 0;
                fraction = 0f;
            } else if (probeY >= last.row().getTop() + Math.max(1, last.row().getHeight())) {
                if (drag.endFlat >= treeRows.size() - 1) {
                    // The block is the tail of the tree: dragging further down means staying put.
                    clearDropTarget(drag);
                    return;
                }
                target = last;
                targetIndex = visible.size() - 1;
                fraction = 1f;
            } else {
                // Between the remaining rows: the hole left by the dragged block.
                clearDropTarget(drag);
                return;
            }
        }
        int top = target.row().getTop();
        int height = Math.max(1, target.row().getHeight());
        float edge = widgets.dp(TREE_EDGE_DP);
        boolean topBand = probeY < top + edge;
        float bottomBandSize = Math.max(edge, target.row().getPaddingBottom());
        boolean bottomBand = probeY >= top + height - bottomBandSize;
        // Outdenting is keyed to the end of the whole (leaf) subtree; a box row's own bottom edge
        // stays inside the box, since its margin row right below is the outdent target.
        TreeRow owner = bottomBand && !target.box()
                ? subtreeEndOwner(visible, targetIndex) : null;
        boolean margin = target.marginOwnerId() != null;
        // The root has no siblings, so both halves of its row insert into it; its lower half must
        // never fall back to "after root", which has no parent and would cancel the drop.
        boolean rootTarget = !margin && target.box() && target.depth() == 0;
        DropZone zone;
        if (margin) {
            zone = DropZone.AFTER;
        } else if (rootTarget) {
            zone = DropZone.INTO;
        } else if (target.box()) {
            if (topBand) {
                zone = DropZone.BEFORE;
            } else if (session.canMoveInto(drag.dragged.id(), target.id())) {
                zone = DropZone.INTO;
            } else {
                zone = fraction < 0.5f ? DropZone.BEFORE : DropZone.AFTER;
            }
        } else if (owner != null) {
            zone = DropZone.AFTER;
        } else {
            zone = fraction < 0.5f ? DropZone.BEFORE : DropZone.AFTER;
        }
        TreeRow anchor = zone == DropZone.AFTER && owner != null ? owner : target;
        String parentId;
        int index;
        if (margin) {
            parentId = target.parentId();
            index = target.indexInParent();
        } else {
            switch (zone) {
                case INTO -> {
                    parentId = target.id();
                    index = 0;
                }
                case BEFORE -> {
                    parentId = target.parentId();
                    index = target.indexInParent();
                }
                default -> {
                    parentId = anchor.parentId();
                    index = anchor.indexInParent() + 1;
                }
            }
        }
        // The root is already an ancestor of every node, so dropping into it cannot add a new
        // background nesting level; bypassing the check keeps root drops from silently snapping back.
        if (parentId == null || (!rootTarget && !session.canMoveInto(drag.dragged.id(), parentId))) {
            clearDropTarget(drag);
            return;
        }
        // Preview the indent of the resolved parent slot, not the hovered row: hovering a margin
        // row that already sits right after the dragged node is a no-op and must not outdent.
        TreeRow parentRow = findTreeRow(parentId);
        int targetDepth = parentRow == null ? drag.dragged.depth() : parentRow.depth() + 1;
        if (target == drag.hover && zone == drag.zone && index == drag.index
                && targetDepth == drag.targetDepth && parentId.equals(drag.parentId)) {
            return;
        }
        drag.hover = target;
        drag.zone = zone;
        drag.parentId = parentId;
        drag.index = index;
        drag.targetDepth = targetDepth;
        updateTreeShifts(drag);
    }

    /**
     * The box subtree that ends at this row, moving one level out: a box row ends itself, a leaf
     * ends its parent. Returns {@code null} when the next visible row still belongs to that subtree.
     */
    private static TreeRow subtreeEndOwner(List<TreeRow> rows, int index) {
        TreeRow row = rows.get(index);
        int nextDepth = index + 1 < rows.size() ? rows.get(index + 1).depth() : 0;
        if (row.box()) {
            return nextDepth <= row.depth() ? row : null;
        }
        int parentDepth = row.depth() - 1;
        if (parentDepth < 1 || nextDepth > parentDepth) {
            return null;
        }
        for (int i = index - 1; i >= 0; i--) {
            TreeRow candidate = rows.get(i);
            if (candidate.marginOwnerId() != null) {
                continue;
            }
            if (candidate.depth() == parentDepth) {
                return candidate;
            }
            if (candidate.depth() < parentDepth) {
                break;
            }
        }
        return null;
    }

    private static boolean inDraggedBlock(TreeDrag drag, int flatIndex) {
        return flatIndex >= drag.startFlat && flatIndex <= drag.endFlat;
    }

    private void clearDropTarget(TreeDrag drag) {
        if (drag.hover == null && drag.parentId == null && drag.index < 0) {
            return;
        }
        drag.hover = null;
        drag.parentId = null;
        drag.index = -1;
        drag.targetDepth = drag.dragged.depth();
        cancelShiftAnimations();
        for (TreeRow row : treeRows) {
            shiftY(row, 0f);
            shiftX(row, 0f);
        }
    }

    /** Opens a gap the size of the dragged subtree under the pointer and previews its depth. */
    private void updateTreeShifts(TreeDrag drag) {
        cancelShiftAnimations();
        List<TreeRow> without = new ArrayList<>();
        for (int i = 0; i < treeRows.size(); i++) {
            if (!inDraggedBlock(drag, i)) {
                without.add(treeRows.get(i));
            }
        }
        int slot = insertionSlot(drag.hover, drag.zone, drag.startFlat, without);
        int start = Math.min(drag.startFlat, without.size());
        float shift = drag.blockHeight * 0.5f;
        for (int i = 0; i < without.size(); i++) {
            TreeRow row = without.get(i);
            float target = 0f;
            if (i >= start && i < slot) {
                target = -shift;
            } else if (i >= slot && i < start) {
                target = shift;
            }
            shiftY(row, target);
        }
        float indent = (drag.targetDepth - drag.dragged.depth()) * widgets.dp(TREE_INDENT_DP) * 0.5f;
        for (int i = drag.startFlat; i <= drag.endFlat; i++) {
            shiftX(treeRows.get(i), indent);
        }
    }

    private void shiftY(TreeRow row, float target) {
        View view = row.row();
        if (Math.abs(view.getTranslationY() - target) < 0.1f) {
            view.setTranslationY(target);
            return;
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y,
                view.getTranslationY(), target);
        animator.setDuration(TREE_SHIFT_MS);
        animator.setInterpolator(TREE_SHIFT_SPRING);
        treeShiftAnimators.add(animator);
        animator.start();
    }

    private void shiftX(TreeRow row, float target) {
        View view = row.row();
        if (Math.abs(view.getTranslationX() - target) < 0.1f) {
            view.setTranslationX(target);
            return;
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_X,
                view.getTranslationX(), target);
        animator.setDuration(TREE_SHIFT_MS);
        animator.setInterpolator(TREE_SHIFT_SPRING);
        treeShiftAnimators.add(animator);
        animator.start();
    }

    static int insertionSlot(TreeRow target, DropZone zone, int startFlat, List<TreeRow> without) {
        if (target == null) {
            return Math.min(startFlat, without.size());
        }
        int position = without.indexOf(target);
        if (position < 0) {
            return without.size();
        }
        if (zone == DropZone.BEFORE) {
            return position;
        }
        if (zone == DropZone.INTO) {
            // Into-zone drops become the first child, right below the box row.
            return position + 1;
        }
        if (target.marginOwnerId() != null) {
            // The margin row already ends the owner's whole subtree, so nothing below it belongs to
            // that owner; a depth walk would wrongly skip the owner's deeper siblings.
            return position + 1;
        }
        int depth = target.depth();
        int last = position;
        for (int i = position + 1; i < without.size(); i++) {
            if (without.get(i).depth() <= depth) {
                break;
            }
            last = i;
        }
        return last + 1;
    }

    private void applyTreeDrop(TreeDrag drag) {
        Map<String, RowGeometry> geometry = snapshotTreeRows();
        resetRowTransforms();
        if (session.draft == null || drag.parentId == null) {
            // No valid slot: spring the block back into place instead of teleporting it.
            pendingSettle = null;
            settleRows(geometry);
            return;
        }
        pendingSettle = geometry;
        HudLayoutEdits.EditResult result =
                HudLayoutEdits.moveTo(session.draft, drag.dragged.id(), drag.parentId, drag.index);
        if (result.document().equals(session.draft)) {
            pendingSettle = null;
            settleRows(geometry);
            return;
        }
        // The settle spring owns the drop animation; a layout transition on top would double it.
        int generation = ++treeTransitionGeneration;
        treeContent.setLayoutTransition(null);
        session.applyEdit(result);
        treeContent.postDelayed(() -> {
            if (generation == treeTransitionGeneration) {
                treeContent.setLayoutTransition(treeTransition);
            }
        }, 100);
    }

    View.OnTouchListener listenerFor(String rowId) {
        return new TreeDragTouchListener(rowId);
    }

    private final class TreeDragTouchListener implements View.OnTouchListener {
        private final String rowId;
        private TreeRow entry;
        private float downRawX;
        private float downRawY;
        private float contentTopRaw;
        private boolean pressed;

        private TreeDragTouchListener(String rowId) {
            this.rowId = rowId;
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    entry = findTreeRow(rowId);
                    if (session.draft == null || entry == null || entry.depth() == 0
                            || entry.marginOwnerId() != null) {
                        return false;
                    }
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    contentTopRaw = downRawY - entry.row().getTop();
                    pressed = true;
                    view.setPressed(true);
                    host.setPanelDragLocked(true);
                    ViewParent parent = treeContent.getParent();
                    if (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!pressed) {
                        return false;
                    }
                    if (activeDrag == null) {
                        if (Math.abs(event.getRawX() - downRawX) < widgets.dp(TREE_DRAG_SLOP_DP)
                                && Math.abs(event.getRawY() - downRawY) < widgets.dp(TREE_DRAG_SLOP_DP)) {
                            return true;
                        }
                        beginDrag(entry, contentTopRaw, downRawY, event.getRawY());
                        if (activeDrag == null) {
                            return true;
                        }
                    }
                    dragRawY = event.getRawY();
                    float dy = dragRawY - downRawY;
                    for (int i = activeDrag.startFlat; i <= activeDrag.endFlat; i++) {
                        treeRows.get(i).row().setTranslationY(dy * 0.5f);
                    }
                    updateDropTarget(activeDrag, dragRawY - activeDrag.contentTopRaw);
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!pressed) {
                        return false;
                    }
                    pressed = false;
                    view.setPressed(false);
                    host.setPanelDragLocked(false);
                    ViewParent parent = treeContent.getParent();
                    if (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(false);
                    }
                    TreeDrag drag = activeDrag;
                    activeDrag = null;
                    dragScrollLooping = false;
                    if (drag == null) {
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            session.select(rowId);
                        }
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        applyTreeDrop(drag);
                    } else {
                        cancelTreeAnimations();
                        resetRowTransforms();
                    }
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
    }

    private void beginDrag(TreeRow entry, float contentTopRaw, float downRawY, float rawY) {
        int startFlat = treeRows.indexOf(entry);
        if (startFlat < 0) {
            return;
        }
        int endFlat = startFlat;
        while (endFlat + 1 < treeRows.size()) {
            TreeRow next = treeRows.get(endFlat + 1);
            boolean nested = next.depth() > entry.depth();
            boolean ownMargin = next.marginOwnerId() != null
                    && next.marginOwnerId().equals(entry.id());
            if (!nested && !ownMargin) {
                break;
            }
            endFlat++;
        }
        cancelTreeAnimations();
        resetRowTransforms();
        float blockHeight = Math.max(1f, treeRows.get(endFlat).row().getBottom()
                - entry.row().getTop());
        float startContentY = downRawY - contentTopRaw;
        activeDrag = new TreeDrag(entry, startFlat, endFlat, contentTopRaw, blockHeight,
                startContentY);
        dragRawY = rawY;
        for (int i = startFlat; i <= endFlat; i++) {
            treeRows.get(i).row().setTranslationZ(widgets.dp(4));
        }
        entry.row().setAlpha(0.9f);
        startDragScrollLoop();
    }

    private void startDragScrollLoop() {
        if (dragScrollLooping || session.released) {
            return;
        }
        dragScrollLooping = true;
        widgets.root.postOnAnimation(this::dragScrollTick);
    }

    /** Keeps extending the dragged gap while the pointer rests near a rail edge. */
    private void dragScrollTick() {
        if (!dragScrollLooping) {
            return;
        }
        TreeDrag drag = activeDrag;
        if (drag == null || session.released) {
            dragScrollLooping = false;
            return;
        }
        int delta = host.autoScrollStructure(dragRawY);
        if (delta != 0) {
            drag.contentTopRaw -= delta;
            updateDropTarget(drag, dragRawY - drag.contentTopRaw);
        }
        widgets.root.postOnAnimation(this::dragScrollTick);
    }
}
