package indi.etern.musichud.client.ui.hud.layout.doc;

import indi.etern.musichud.client.ui.hud.layout.SizeSpec;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Structural and semantic checks for a layout document. */
public final class HudLayoutValidator {
    public List<LayoutIssue> validate(HudLayoutDocument document) {
        List<LayoutIssue> issues = new ArrayList<>();
        if (document.version() > HudLayoutDocument.CURRENT_VERSION) {
            issues.add(LayoutIssue.error("$.version",
                    "document version " + document.version() + " is newer than " + HudLayoutDocument.CURRENT_VERSION));
        }
        if (document.scale() <= 0) {
            issues.add(LayoutIssue.error("$.scale", "scale must be positive"));
        }
        Set<String> ids = new HashSet<>();
        Set<HudElementKind> kinds = new HashSet<>();
        walk(document.root(), "$.root", ids, kinds, issues, false);
        for (int i = 0; i < document.unused().size(); i++) {
            NodeDoc.LeafDoc leaf = document.unused().get(i);
            String path = "$.unused[" + i + "]";
            if (!ids.add(leaf.id())) {
                issues.add(LayoutIssue.error(path, "duplicate node id '" + leaf.id() + "'"));
            }
            checkKind(leaf, path, kinds, issues);
        }
        requireRootMode(document.root(), "width", document.root().style().width(), issues);
        requireRootMode(document.root(), "height", document.root().style().height(), issues);
        return issues;
    }

    private void walk(NodeDoc node, String path, Set<String> ids,
                      Set<HudElementKind> kinds, List<LayoutIssue> issues, boolean ancestorBackground) {
        if (node instanceof NodeDoc.LeafDoc leaf) {
            if (!ids.add(leaf.id())) {
                issues.add(LayoutIssue.error(path, "duplicate node id '" + leaf.id() + "'"));
            }
            checkKind(leaf, path, kinds, issues);
            if (leaf.kind().isText() && leaf.style().length("fontSize") == null) {
                issues.add(LayoutIssue.error(path + ".fontSize", "text elements need a fontSize"));
            }
            if (!leaf.kind().isText() && (leaf.style().has("template")
                    || leaf.style().has("textAlign") || leaf.style().has("textColor"))) {
                issues.add(LayoutIssue.warning(path, "template/textAlign/textColor only apply to text elements"));
            }
            if (leaf.kind().isText()) {
                String template = leaf.style().template();
                if (template == null || template.isBlank()) {
                    issues.add(LayoutIssue.warning(path + ".template", "text element has an empty template"));
                }
            }
            checkSizes(leaf.style(), path, issues);
            checkVisibleWhen(leaf.style(), path, issues);
            return;
        }
        NodeDoc.BoxDoc box = (NodeDoc.BoxDoc) node;
        if (box.id() == null || box.id().isBlank()) {
            issues.add(LayoutIssue.error(path, "box needs an id"));
        } else if (!ids.add(box.id())) {
            issues.add(LayoutIssue.error(path, "duplicate node id '" + box.id() + "'"));
        }
        checkSizes(box.style(), path, issues);
        checkVisibleWhen(box.style(), path, issues);
        boolean hasBackground = box.style().background() != null;
        if (hasBackground && ancestorBackground) {
            issues.add(LayoutIssue.error(path + ".background",
                    "a box cannot have a background inside another background box"));
        }
        boolean childHasBackground = ancestorBackground || hasBackground;
        for (int i = 0; i < box.children().size(); i++) {
            walk(box.children().get(i), path + ".children[" + i + "]", ids, kinds, issues,
                    childHasBackground);
        }
    }

    private void checkKind(NodeDoc.LeafDoc leaf, String path, Set<HudElementKind> kinds,
                           List<LayoutIssue> issues) {
        if (leaf.kind().isText()) {
            return;
        }
        if (!kinds.add(leaf.kind())) {
            issues.add(LayoutIssue.error(path, "duplicate element '" + leaf.kind().id() + "'"));
        }
    }

    private void checkVisibleWhen(StyleDoc style, String path, List<LayoutIssue> issues) {
        String expression = style.text("visibleWhen");
        if (expression == null || expression.isBlank()) {
            return;
        }
        HudCondition condition = HudCondition.parse(expression);
        if (condition.error() != null) {
            issues.add(LayoutIssue.error(path + ".visibleWhen", condition.error()));
            return;
        }
        if (!condition.unknownNames().isEmpty()) {
            issues.add(LayoutIssue.error(path + ".visibleWhen",
                    "unknown signal(s): " + String.join(", ", condition.unknownNames())));
        }
    }

    private void checkSizes(StyleDoc style, String path, List<LayoutIssue> issues) {
        checkSize(style.width(), path + ".width", issues);
        checkSize(style.height(), path + ".height", issues);
    }

    private void checkSize(SizeDoc size, String path, List<LayoutIssue> issues) {
        if (size.mode() == SizeSpec.Mode.FIXED && (size.min() != null || size.max() != null)) {
            issues.add(LayoutIssue.error(path, "fixed sizes cannot carry min/max"));
        }
        if (size.min() != null && size.max() != null
                && size.min().toPx(1f) > size.max().toPx(1f)) {
            issues.add(LayoutIssue.error(path, "min is greater than max"));
        }
        if (size.mode() == SizeSpec.Mode.FIXED && size.value() == null) {
            issues.add(LayoutIssue.error(path, "fixed size needs a value"));
        }
    }

    private void requireRootMode(NodeDoc.BoxDoc root, String axis, SizeDoc size, List<LayoutIssue> issues) {
        if (size.mode() == SizeSpec.Mode.MATCH_PARENT) {
            issues.add(LayoutIssue.error("$.root." + axis, "root cannot match the parent"));
        }
    }
}
