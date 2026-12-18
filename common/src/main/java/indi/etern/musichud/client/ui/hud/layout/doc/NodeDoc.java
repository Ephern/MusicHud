package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.FlexDirection;

import java.util.List;

/** One node of the layout document: a flex container or a functional element. */
public sealed interface NodeDoc permits NodeDoc.BoxDoc, NodeDoc.LeafDoc {
    String id();

    StyleDoc style();

    record BoxDoc(String id, FlexDirection direction, StyleDoc style, List<NodeDoc> children)
            implements NodeDoc {
        public BoxDoc {
            children = List.copyOf(children);
        }

        public BoxDoc withChildren(List<NodeDoc> newChildren) {
            return new BoxDoc(id, direction, style, newChildren);
        }

        public BoxDoc withStyle(StyleDoc newStyle) {
            return new BoxDoc(id, direction, newStyle, children);
        }
    }

    /** Fixed elements use their kind id; {@link HudElementKind#TEXT} instances pick their own id. */
    record LeafDoc(String id, HudElementKind kind, StyleDoc style) implements NodeDoc {
        public LeafDoc {
            if (id == null || id.isBlank()) {
                id = kind.id();
            }
            if (!kind.supportsRadius()) {
                style = style.without("radius");
            }
        }

        public LeafDoc(HudElementKind kind, StyleDoc style) {
            this(kind.id(), kind, style);
        }

        public LeafDoc withStyle(StyleDoc newStyle) {
            return new LeafDoc(id, kind, newStyle);
        }
    }
}
