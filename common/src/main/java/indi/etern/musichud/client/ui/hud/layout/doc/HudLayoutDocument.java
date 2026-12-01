package indi.etern.musichud.client.ui.hud.layout.doc;

import java.util.List;

/** One HUD layout document. Immutable; the editor keeps snapshots of it for undo. */
public record HudLayoutDocument(int version, float scale, NodeDoc.BoxDoc root,
                                List<NodeDoc.LeafDoc> unused) {
    public static final int CURRENT_VERSION = 1;

    public HudLayoutDocument {
        if (scale <= 0) {
            scale = 1f;
        }
        unused = unused == null ? List.of() : List.copyOf(unused);
    }

    public HudLayoutDocument(int version, float scale, NodeDoc.BoxDoc root) {
        this(version, scale, root, List.of());
    }

    public HudLayoutDocument withScale(float newScale) {
        return new HudLayoutDocument(version, newScale, root, unused);
    }

    public HudLayoutDocument withRoot(NodeDoc.BoxDoc newRoot) {
        return new HudLayoutDocument(version, scale, newRoot, unused);
    }

    /** Elements detached from the tree during this editing session; never written to the file. */
    public HudLayoutDocument withUnused(List<NodeDoc.LeafDoc> newUnused) {
        return new HudLayoutDocument(version, scale, root, newUnused);
    }
}
