package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.FlexDirection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Immutable document edits. */
public final class HudLayoutEdits {
    private HudLayoutEdits() {
    }

    /** Document after an edit plus the node the editor should keep selected. */
    public record EditResult(HudLayoutDocument document, String selectedId) {
    }

    public static HudLayoutDocument mapNode(HudLayoutDocument document, String id,
                                            UnaryOperator<StyleDoc> edit) {
        NodeDoc root = mapNode(document.root(), id, edit);
        return root == document.root() ? document : document.withRoot((NodeDoc.BoxDoc) root);
    }

    public static EditResult insert(HudLayoutDocument document, String parentId, int index,
                                    NodeDoc node) {
        NodeDoc.BoxDoc root = insertInto(document.root(), parentId, index, node);
        if (root == document.root()) {
            return unchanged(document);
        }
        List<NodeDoc.LeafDoc> unused = document.unused();
        if (node instanceof NodeDoc.LeafDoc leaf) {
            unused = withoutId(unused, leaf.id());
        }
        return new EditResult(document.withRoot(root).withUnused(unused), node.id());
    }

    /** Removes a node; elements inside it move to the unused list instead of disappearing. */
    public static EditResult remove(HudLayoutDocument document, String id) {
        if (id == null || id.equals(document.root().id())) {
            return unchanged(document);
        }
        String parentId = parentOf(document, id);
        List<NodeDoc.LeafDoc> detached = new ArrayList<>();
        NodeDoc.BoxDoc root = removeFrom(document.root(), id, detached);
        if (root == document.root()) {
            return unchanged(document);
        }
        List<NodeDoc.LeafDoc> unused = new ArrayList<>(document.unused());
        Set<String> present = new HashSet<>();
        for (NodeDoc.LeafDoc leaf : unused) {
            present.add(leaf.id());
        }
        for (NodeDoc.LeafDoc leaf : detached) {
            // Text components are disposable; undo restores them. Only fixed elements need the
            // unused parking list because each may exist at most once.
            if (leaf.kind().isText()) {
                continue;
            }
            if (present.add(leaf.id())) {
                unused.add(leaf);
            }
        }
        return new EditResult(document.withRoot(root).withUnused(unused), parentId);
    }

    /** Moves a subtree into {@code parentId}; a same-parent {@code index} is pre-removal. */
    public static EditResult moveTo(HudLayoutDocument document, String id, String parentId, int index) {
        if (id == null || parentId == null || id.equals(parentId)
                || id.equals(document.root().id())) {
            return unchanged(document);
        }
        NodeDoc moving = findNode(document.root(), id);
        NodeDoc target = findNode(document.root(), parentId);
        if (moving == null || !(target instanceof NodeDoc.BoxDoc)) {
            return unchanged(document);
        }
        if (isDescendant(moving, parentId)) {
            return unchanged(document);
        }
        String oldParent = parentOf(document, id);
        int oldIndex = indexOf(document, id);
        NodeDoc.BoxDoc without = removeFrom(document.root(), id, new ArrayList<>());
        if (without == document.root()) {
            return unchanged(document);
        }
        int at = index;
        if (parentId.equals(oldParent) && oldIndex >= 0 && oldIndex < index) {
            at--;
        }
        NodeDoc.BoxDoc root = insertInto(without, parentId, at, moving);
        if (root == without || root.equals(document.root())) {
            return unchanged(document);
        }
        return new EditResult(document.withRoot(root), id);
    }

    /** Replaces a node with a new box whose only child is the node. */
    public static EditResult wrap(HudLayoutDocument document, String id, FlexDirection direction) {
        if (id == null || id.equals(document.root().id())) {
            return unchanged(document);
        }
        NodeDoc node = findNode(document.root(), id);
        if (node == null) {
            return unchanged(document);
        }
        String newId = newId(document);
        String name = uniqueName(document,
                direction == FlexDirection.ROW ? "row" : "col", null);
        NodeDoc.BoxDoc wrapper = new NodeDoc.BoxDoc(newId, name, direction, StyleDoc.EMPTY, List.of(node));
        NodeDoc.BoxDoc root = replace(document.root(), id, wrapper);
        if (root == document.root()) {
            return unchanged(document);
        }
        return new EditResult(document.withRoot(root), newId);
    }

    /** Renames a box or a text component; a colliding name gets a {@code _1}, {@code _2}… suffix. */
    public static EditResult rename(HudLayoutDocument document, String oldId, String requested) {
        if (oldId == null) {
            return unchanged(document);
        }
        NodeDoc node = findNode(document.root(), oldId);
        boolean box = node instanceof NodeDoc.BoxDoc;
        boolean text = node instanceof NodeDoc.LeafDoc leaf && leaf.kind().isText();
        if (!box && !text) {
            return unchanged(document);
        }
        String name = uniqueName(document, requested, oldId);
        if (name == null || name.equals(node.name())) return unchanged(document);
        NodeDoc renamed = node instanceof NodeDoc.BoxDoc b
                ? new NodeDoc.BoxDoc(oldId, name, b.direction(), b.style(), b.children())
                : new NodeDoc.LeafDoc(oldId, name, HudElementKind.TEXT, node.style());
        NodeDoc.BoxDoc root;
        if (oldId.equals(document.root().id())){
            if (renamed instanceof NodeDoc.BoxDoc) {
                root = (NodeDoc.BoxDoc) renamed;
            } else {
                throw new IllegalStateException("root is not a box");
            }
        } else {
            root = replace(document.root(), oldId, renamed);
        }
        return new EditResult(document.withRoot(root), oldId);
    }

    public static EditResult setDirection(HudLayoutDocument document, String id,
                                          FlexDirection direction) {
        if (id == null || direction == null) {
            return unchanged(document);
        }
        NodeDoc node = findNode(document.root(), id);
        if (!(node instanceof NodeDoc.BoxDoc(
                String id1, String name, FlexDirection direction1, StyleDoc style, List<NodeDoc> children
        )) || direction1 == direction) {
            return unchanged(document);
        }
        NodeDoc.BoxDoc updated = new NodeDoc.BoxDoc(id1, name, direction, style, children);
        NodeDoc.BoxDoc root = id.equals(document.root().id())
                ? updated : replace(document.root(), id, updated);
        if (root == document.root()) {
            return unchanged(document);
        }
        return new EditResult(document.withRoot(root), id);
    }

    public static NodeDoc findNode(NodeDoc node, String id) {
        if (id == null) {
            return null;
        }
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

    /** Id of the box that directly contains {@code id}, or {@code null} for the root. */
    public static String parentOf(HudLayoutDocument document, String id) {
        return parentOf(document.root(), id);
    }

    public static int indexOf(HudLayoutDocument document, String id) {
        return indexOf(document.root(), id);
    }

    public static boolean isDescendant(NodeDoc ancestor, String id) {
        return !ancestor.id().equals(id) && findNode(ancestor, id) != null;
    }

    public static String newId(HudLayoutDocument document) {
        while (true) {
            String id = NodeDoc.newId();
            if (findNode(document.root(), id) == null
                    && document.unused().stream().noneMatch(leaf -> leaf.id().equals(id))) return id;
        }
    }

    public static boolean containsKind(NodeDoc node, HudElementKind kind) {
        if (node instanceof NodeDoc.LeafDoc leaf) return leaf.kind() == kind;
        return ((NodeDoc.BoxDoc) node).children().stream().anyMatch(child -> containsKind(child, kind));
    }

    public static String uniqueName(HudLayoutDocument document, String requested, String currentId) {
        String base = requested == null ? "" : requested.strip();
        if (base.isEmpty()) return null;
        Set<String> names = new HashSet<>();
        collectNames(document.root(), names, currentId);
        for (NodeDoc.LeafDoc leaf : document.unused()) names.add(leaf.name());
        if (!names.contains(base)) {
            return base;
        }
        for (int suffix = 1; ; suffix++) {
            String candidate = base + "_" + suffix;
            if (!names.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static EditResult unchanged(HudLayoutDocument document) {
        return new EditResult(document, null);
    }

    private static NodeDoc mapNode(NodeDoc node, String id, UnaryOperator<StyleDoc> edit) {
        if (node.id().equals(id)) {
            StyleDoc updated = edit.apply(node.style());
            if (updated == node.style()) {
                return node;
            }
            return node instanceof NodeDoc.BoxDoc box ? box.withStyle(updated) : ((NodeDoc.LeafDoc) node).withStyle(updated);
        }
        if (node instanceof NodeDoc.BoxDoc box) {
            List<NodeDoc> children = null;
            for (int i = 0; i < box.children().size(); i++) {
                NodeDoc child = box.children().get(i);
                NodeDoc updated = mapNode(child, id, edit);
                if (updated != child) {
                    if (children == null) {
                        children = new ArrayList<>(box.children());
                    }
                    children.set(i, updated);
                }
            }
            if (children != null) {
                return box.withChildren(children);
            }
        }
        return node;
    }

    private static NodeDoc.BoxDoc insertInto(NodeDoc.BoxDoc box, String parentId, int index,
                                             NodeDoc node) {
        if (box.id().equals(parentId)) {
            List<NodeDoc> children = new ArrayList<>(box.children());
            int at = index < 0 || index > children.size() ? children.size() : index;
            children.add(at, node);
            return box.withChildren(children);
        }
        return mapBox(box, child -> child instanceof NodeDoc.BoxDoc nested
                ? insertInto(nested, parentId, index, node) : child);
    }

    private static NodeDoc.BoxDoc removeFrom(NodeDoc.BoxDoc box, String id,
                                             List<NodeDoc.LeafDoc> detached) {
        List<NodeDoc> children = box.children();
        for (int i = 0; i < children.size(); i++) {
            NodeDoc child = children.get(i);
            if (child.id().equals(id)) {
                collectLeaves(child, detached);
                List<NodeDoc> copy = new ArrayList<>(children);
                copy.remove(i);
                return box.withChildren(copy);
            }
        }
        return mapBox(box, child -> child instanceof NodeDoc.BoxDoc nested
                ? removeFrom(nested, id, detached) : child);
    }

    private static NodeDoc.BoxDoc replace(NodeDoc.BoxDoc box, String id, NodeDoc replacement) {
        List<NodeDoc> children = box.children();
        for (int i = 0; i < children.size(); i++) {
            if (children.get(i).id().equals(id)) {
                List<NodeDoc> copy = new ArrayList<>(children);
                copy.set(i, replacement);
                return box.withChildren(copy);
            }
        }
        return mapBox(box, child -> child instanceof NodeDoc.BoxDoc nested
                ? replace(nested, id, replacement) : child);
    }

    private static NodeDoc.BoxDoc mapBox(NodeDoc.BoxDoc box,
                                         UnaryOperator<NodeDoc> edit) {
        List<NodeDoc> children = box.children();
        List<NodeDoc> copy = null;
        for (int i = 0; i < children.size(); i++) {
            NodeDoc child = children.get(i);
            NodeDoc updated = edit.apply(child);
            if (updated != child) {
                if (copy == null) {
                    copy = new ArrayList<>(children);
                }
                copy.set(i, updated);
            }
        }
        return copy == null ? box : box.withChildren(copy);
    }

    private static void collectLeaves(NodeDoc node, List<NodeDoc.LeafDoc> out) {
        if (node instanceof NodeDoc.LeafDoc leaf) {
            out.add(leaf);
            return;
        }
        for (NodeDoc child : ((NodeDoc.BoxDoc) node).children()) {
            collectLeaves(child, out);
        }
    }

    private static void collectNames(NodeDoc node, Set<String> out, String except) {
        if (!node.id().equals(except)) out.add(node.name());
        if (node instanceof NodeDoc.BoxDoc box) {
            for (NodeDoc child : box.children()) {
                collectNames(child, out, except);
            }
        }
    }

    private static List<NodeDoc.LeafDoc> withoutId(List<NodeDoc.LeafDoc> unused, String id) {
        if (unused.stream().noneMatch(leaf -> leaf.id().equals(id))) {
            return unused;
        }
        List<NodeDoc.LeafDoc> result = new ArrayList<>(unused.size());
        for (NodeDoc.LeafDoc leaf : unused) {
            if (!leaf.id().equals(id)) {
                result.add(leaf);
            }
        }
        return result;
    }

    private static String parentOf(NodeDoc node, String id) {
        if (!(node instanceof NodeDoc.BoxDoc box)) {
            return null;
        }
        for (NodeDoc child : box.children()) {
            if (child.id().equals(id)) {
                return box.id();
            }
            String found = parentOf(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static int indexOf(NodeDoc node, String id) {
        if (!(node instanceof NodeDoc.BoxDoc box)) {
            return -1;
        }
        List<NodeDoc> children = box.children();
        for (int i = 0; i < children.size(); i++) {
            if (children.get(i).id().equals(id)) {
                return i;
            }
            int found = indexOf(children.get(i), id);
            if (found >= 0) {
                return found;
            }
        }
        return -1;
    }
}
