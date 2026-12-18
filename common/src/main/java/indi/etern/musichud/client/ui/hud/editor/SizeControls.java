package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.hud.layout.SizeSpec;
import indi.etern.musichud.client.ui.hud.layout.doc.Length;
import indi.etern.musichud.client.ui.hud.layout.doc.SizeDoc;
import indi.etern.musichud.client.ui.hud.layout.doc.StyleDoc;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared width/height presentation. Each editor owns its input commit timing. */
final class SizeControls {
    final LinearLayout fixed;
    final LinearLayout bounds;
    private final SegmentedBar modes, rootModes;
    private final EditText value, min, max;
    private final Map<String, SizeDoc> previous = new HashMap<>();

    SizeControls(HudEditorWidgets widgets, LinearLayout header, String axis,
                 Function<String, TextView> label, EditText value, EditText min, EditText max) {
        this.value = value;
        this.min = min;
        this.max = max;
        modes = InspectorControls.addBar(header, axis, modeOptions(false), axis.equals("height"));
        rootModes = InspectorControls.addBar(header, axis, modeOptions(true), axis.equals("height"));
        rootModes.setVisibility(View.GONE);

        fixed = row(widgets);
        InspectorControls.addInput(fixed, label.apply("value"), value);
        bounds = row(widgets);
        addBound(widgets, label.apply("min"), min, 0);
        addBound(widgets, label.apply("max"), max, widgets.dp(8));
    }

    private static LinearLayout row(HudEditorWidgets widgets) {
        var row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void addBound(HudEditorWidgets widgets, TextView label, EditText field, int left) {
        label.setPadding(left, 0, widgets.dp(4), 0);
        bounds.addView(label, WRAP_CONTENT, WRAP_CONTENT);
        bounds.addView(field, new LinearLayout.LayoutParams(0, widgets.dp(30), 1f));
    }

    static String[] modeOptions(boolean root) {
        return root ? new String[]{"fixed", "wrap"} : new String[]{"fixed", "wrap", "match"};
    }

    void onModeSelected(SegmentedBar.OnItemSelectedListener listener) {
        rootModes.setOnItemSelectedListener(listener);
        modes.setOnItemSelectedListener(listener);
    }

    void refresh(SizeDoc size, boolean inherited, boolean root) {
        rootModes.setVisibility(root ? View.VISIBLE : View.GONE);
        modes.setVisibility(root ? View.GONE : View.VISIBLE);
        (root ? rootModes : modes).setSelectedIndex(switch (size.mode()) {
            case FIXED -> 0;
            case WRAP_CONTENT -> 1;
            case MATCH_PARENT -> 2;
        }, false);
        if (size.isFixed()) {
            show(value, size.value(), "0", inherited);
        } else {
            show(min, size.min(), "0", inherited);
            show(max, size.max(), "auto", inherited);
        }
    }

    private static void show(EditText input, Length length, String fallback, boolean inherited) {
        String text = length == null ? "" : HudInspectorFields.formatLength(length);
        InspectorControls.showInput(input, text, fallback, inherited);
    }

    SizeDoc switchMode(String node, SizeDoc size, String choice) {
        return switchMode(previous, node, size, choice);
    }

    static SizeDoc switchMode(Map<String, SizeDoc> previous, String node, SizeDoc size, String choice) {
        SizeSpec.Mode mode = StyleDoc.mode(choice);
        if (mode == size.mode()) return size;
        if (!size.isFixed() && mode != SizeSpec.Mode.FIXED) {
            return new SizeDoc(mode, null, size.min(), size.max());
        }
        SizeDoc cached = previous.put(node, size);
        if (mode == SizeSpec.Mode.FIXED) {
            return cached != null && cached.isFixed() ? cached : SizeDoc.fixed(Length.du(10));
        }
        return new SizeDoc(mode, null, cached == null ? null : cached.min(), cached == null ? null : cached.max());
    }

    static SizeDoc edit(SizeDoc size, String field, String raw) {
        Length parsed = raw.isBlank() ? null : Length.parse(raw);
        if (!raw.isBlank() && (parsed == null || !Float.isFinite(parsed.value()))) return null;
        if (size.isFixed()) return field.equals("value") && parsed != null ? SizeDoc.fixed(parsed) : null;
        return switch (field) {
            case "min" -> new SizeDoc(size.mode(), size.value(), parsed, size.max());
            case "max" -> new SizeDoc(size.mode(), size.value(), size.min(), parsed);
            default -> null;
        };
    }
}
