package indi.etern.musichud.client.ui.hud.layout;

import java.util.Collections;
import java.util.Map;

/**
 * Root node plus element-id lookup of one compiled layout. {@link #measureAndArrange} skips the pass
 * while the tree is clean and the available size is unchanged.
 */
public final class LayoutTree {
    private final LayoutNode root;
    private final Map<String, LayoutNode> nodes;
    private boolean dirty = true;
    private float lastWidth = Float.NaN;
    private float lastHeight = Float.NaN;

    LayoutTree(LayoutNode root, Map<String, LayoutNode> nodes) {
        this.root = root;
        this.nodes = Collections.unmodifiableMap(nodes);
    }

    public LayoutNode root() {
        return root;
    }

    public LayoutNode node(String elementId) {
        return nodes.get(elementId);
    }

    public void invalidate() {
        dirty = true;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void measureAndArrange(float availableWidth, float availableHeight) {
        if (!dirty && availableWidth == lastWidth && availableHeight == lastHeight) {
            return;
        }
        root.measureRoot(availableWidth, availableHeight);
        root.arrange(0, 0);
        lastWidth = availableWidth;
        lastHeight = availableHeight;
        dirty = false;
    }
}
