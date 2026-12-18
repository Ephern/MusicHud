package indi.etern.musichud.client.ui.hud.layout;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles a {@link LayoutSpec} into a {@link LayoutTree}, binding leaf element ids to the targets
 * and measure functions registered in {@link LayoutSlotRegistry}.
 */
public final class LayoutCompiler {
    private LayoutCompiler() {
    }

    public static LayoutTree compile(LayoutSpec spec, LayoutSlotRegistry slots) {
        Map<String, LayoutNode> nodes = new HashMap<>();
        LayoutNode root = compile(spec, slots, nodes);
        return new LayoutTree(root, nodes);
    }

    private static LayoutNode compile(LayoutSpec spec, LayoutSlotRegistry slots,
                                      Map<String, LayoutNode> nodes) {
        if (spec instanceof BoxSpec box) {
            FlexBox node = box.direction() == FlexDirection.ROW ? new HBox() : new VBox();
            node.setId(box.id());
            node.apply(box.style());
            node.setTarget(slots.boxTarget(box.id()));
            if (box.id() != null && nodes.put(box.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate layout id: " + box.id());
            }
            for (LayoutSpec child : box.children()) {
                node.add(compile(child, slots, nodes));
            }
            return node;
        }
        LeafSpec leaf = (LeafSpec) spec;
        LayoutSlotRegistry.Slot slot = slots.slot(leaf.elementId());
        if (slot == null) {
            throw new IllegalArgumentException("Unregistered layout element: " + leaf.elementId());
        }
        LeafNode node = new LeafNode(slot.measure());
        node.setId(leaf.elementId());
        node.apply(leaf.style());
        node.setTarget(slot.target());
        if (nodes.put(leaf.elementId(), node) != null) {
            throw new IllegalArgumentException("Duplicate layout element: " + leaf.elementId());
        }
        return node;
    }

    static List<String> ids(LayoutSpec spec) {
        return switch (spec) {
            case BoxSpec box -> box.children().stream().flatMap(child -> ids(child).stream()).toList();
            case LeafSpec leaf -> List.of(leaf.elementId());
        };
    }
}
