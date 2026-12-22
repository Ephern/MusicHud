package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.FlexDirection;

import java.util.List;

/** One node of the layout document: a flex container or a functional element. */
public sealed interface NodeDoc permits NodeDoc.BoxDoc, NodeDoc.LeafDoc {
    String id();

    String name();

    static String newId() {
        return java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    StyleDoc style();

    record BoxDoc(String id, String name, FlexDirection direction, StyleDoc style, List<NodeDoc> children)
            implements NodeDoc {
        public BoxDoc(String id, FlexDirection direction, StyleDoc style, List<NodeDoc> children) {
            this(id, id, direction, style, children);
        }

        public BoxDoc {
            if (name == null || name.isBlank()) name = id;
            children = List.copyOf(children);
        }

        public BoxDoc withChildren(List<NodeDoc> newChildren) {
            return new BoxDoc(id, name, direction, style, newChildren);
        }

        public BoxDoc withStyle(StyleDoc newStyle) {
            return new BoxDoc(id, name, direction, newStyle, children);
        }
    }

    record LeafDoc(String id, String name, HudElementKind kind, StyleDoc style) implements NodeDoc {
        public LeafDoc {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("missing leaf id");
            if (name == null || name.isBlank()) name = id;
            if (!kind.supportsRadius()) {
                style = style.without("radius");
            }
        }

        public LeafDoc(String id, HudElementKind kind, StyleDoc style) {
            this(id, id, kind, style);
        }

        public LeafDoc(HudElementKind kind, StyleDoc style) {
            this(newId(), kind.id(), kind, style);
        }

        public LeafDoc withStyle(StyleDoc newStyle) {
            return new LeafDoc(id, name, kind, newStyle);
        }
    }
}
