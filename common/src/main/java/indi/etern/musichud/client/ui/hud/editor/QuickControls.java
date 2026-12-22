package indi.etern.musichud.client.ui.hud.editor;

import com.google.gson.*;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.*;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.HorizontalLevelSlider;
import indi.etern.musichud.client.ui.components.options.AdaptiveFloatOption;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft.Key;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import java.util.*;
import java.util.function.Predicate;
import static icyllis.modernui.view.ViewGroup.LayoutParams.*;
import static indi.etern.musichud.client.ui.hud.editor.PresetBrowser.tr;

final class QuickControls {
    private final LinearLayout parent;
    private final HudEditorWidgets widgets;
    private final Predicate<PresetDraft> save;
    private PresetDraft draft;
    private AdaptiveFloatOption scaleOption;
    private final List<Runnable> refreshChoices = new ArrayList<>();

    private final List<Runnable> refreshRootSizes = new ArrayList<>();

    PresetDraft draft() {
        return draft;
    }

    boolean resizeRoot(PresetDraft next) {
        if (!draft.uuid().equals(next.uuid())) return false;
        if (!next.result().ok()) return false;
        var current = draft.document().root().style();
        var updated = next.document().root().style();
        if (current.width().equals(updated.width()) && current.height().equals(updated.height())) return true;
        if (!save.test(next)) return false;
        draft = next;
        refreshRootSizes.forEach(Runnable::run);
        return true;
    }

    void resize(float scale) {
        Key key = new Key("", "scale");
        if (commit(key, new JsonPrimitive(scale), false) && scaleOption != null) scaleOption.refresh();
    }

    QuickControls(LinearLayout parent, PresetDraft draft, Predicate<PresetDraft> save) {
        this.parent = parent;
        this.widgets = new HudEditorWidgets(parent);
        this.draft = draft;
        this.save = save;
        for (var item : draft.quick()) {
            JsonObject entry = item.getAsJsonObject();
            Key key = Key.of(entry);
            if (allowed(key)) add(key, entry);
        }
    }

    private boolean allowed(Key key) {
        if (key.key().equals("scale")) return true;
        NodeDoc node = HudEditorSession.findNode(draft.document().root(), key.node());
        if (node == null) return false;
        boolean box = node instanceof NodeDoc.BoxDoc;
        return switch (key.key()) {
            case "direction", "background", "background.mix", "background.vividnessMix",
                 "background.blackOverlay", "background.darken", "background.blur" -> box;
            case "radius" -> box || ((NodeDoc.LeafDoc) node).kind().supportsRadius();
            default -> StyleProps.allows(key.key(), box);
        };
    }

    static String label(PresetDraft draft, Key key, JsonObject entry) {
        if (entry.has("labelKey") && entry.get("labelKey").isJsonPrimitive()) {
            String id = entry.get("labelKey").getAsString();
            if (Language.getInstance().has(id)) return I18n.get(id);
        }
        JsonElement label = entry.get("label");
        if (label != null && label.isJsonObject()) {
            var labels = label.getAsJsonObject();
            String lang = Minecraft.getInstance().getLanguageManager().getSelected();
            label = labels.has(lang) ? labels.get(lang) : labels.get("en_us");
        }
        if (label != null && label.isJsonPrimitive()) return label.getAsString();
        if (key.key().equals("scale")) return I18n.get("music_hud.config.layout.hudScale");
        String id = key.node();
        NodeDoc node = HudEditorSession.findNode(draft.document().root(), id);
        String name = node == null ? id : node.name();
        if (Language.getInstance().has("music_hud.config.preset.node." + name)) name = tr("node." + name);
        if (key.key().equals("visible")) return tr("visible", name);
        if (key.key().equals("background") || key.key().startsWith("background.")) {
            String title = tr(key.key());
            return id.equals(draft.document().root().id()) ? title : tr("label", name, title);
        }
        return tr("label", name, InspectorControls.title(key.key()));
    }

    private boolean commit(Key key, JsonElement value, boolean explicit) {
        PresetDraft next;
        try {
            next = draft.set(key, value, explicit);
        } catch (RuntimeException malformed) {
            return false;
        }
        if (!next.result().ok() || !save.test(next)) return false;
        draft = next;
        return true;
    }

    private void add(Key key, JsonObject entry) {
        var row = widgets.toolbarRow(parent);
        String title = label(draft, key, entry);
        String field = key.key();
        var context = parent.getContext();
        String prop = field.equals("background") ? "fluid" : field.replace("background.", "");
        if (field.equals("width") || field.equals("height")) {
            row.addView(InspectorControls.caption(widgets, prop, title), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            addSize(row, key);
            return;
        }
        boolean scale = field.equals("scale");
        boolean bg = field.startsWith("background.");
        JsonElement value = draft.value(key);
        String control = entry.has("control") && entry.get("control").isJsonPrimitive()
                ? entry.get("control").getAsString() : "auto";
        if (!Set.of("radius", "margin", "padding").contains(field) && !control.equals("input") && (scale || bg || (entry.has("min") && entry.has("max")
                && value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()))) {
            double min = number(entry, "min", scale ? .4 : 0);
            double max = number(entry, "max", scale ? 6.4 : field.equals("background.blur") ? 64 : 1);
            double step = number(entry, "step", scale ? .05 : max > 1 ? 1 : .01);
            if (min < max && step > 0 && (max-min)/step >= 1 && (max-min)/step <= 200) {
                double fallback = bg ? Double.parseDouble(HudInspectorFields.backgroundPlaceholder(field.substring(11))) : 1;
                AdaptiveFloatOption option = new AdaptiveFloatOption(context, title,
                        () -> draft.value(key) == null ? fallback : draft.value(key).getAsDouble(),
                        n -> commit(key, new JsonPrimitive(n.floatValue()), false)) {
                    @Override
                    protected SeekBar createSlider(boolean discrete) {
                        return new HorizontalLevelSlider(context);
                    }
                };
                if (scale) scaleOption = option;
                var view = option.setRange(min, max, 1 / step).setLiveUpdate(true)
                        .setDefaultValue(fallback).create(null);
                HudEditorWidgets.styleOption(view);
                if (bg && view.getChildAt(0) instanceof TextView label)
                    InspectorControls.attachHint(label, prop);
                row.addView(view, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
                reset(row, key, option::refresh);
                return;
            }
        }
        var caption = InspectorControls.caption(widgets, prop, title);
        boolean toggleField = Set.of("visible", "marquee", "background").contains(field);
        boolean four = Set.of("padding", "margin", "radius").contains(field);
        boolean choice = !four && InspectorControls.options(field) != null;
        boolean color = field.endsWith("Color");
        boolean plainInput = !toggleField && !four && !choice && !color;
        if (!plainInput) row.addView(caption, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        if (four) {
            addFour(row, key);
            return;
        }
        if (toggleField) {
            var toggle = InspectorControls.addToggle(widgets, row, field);
            boolean background = field.equals("background");
            InspectorControls.showToggle(toggle, background ? value != null : value == null || value.getAsBoolean());
            toggle.setOnClickListener(v -> {
                JsonElement updated = new JsonPrimitive(toggle.isChecked());
                if (background) {
                    if (toggle.isChecked()) updated = draft.hasParentValue(key) ? null : new JsonObject();
                    else updated = draft.hasParentValue(key) ? JsonNull.INSTANCE : null;
                }
                boolean ok = commit(key, updated, false);
                InspectorControls.showToggle(toggle, ok == toggle.isChecked());
            });
            return;
        }
        if (choice) {
            var choices = new InspectorControls.ChoiceField(row, field, pick -> {
                commit(key, new JsonPrimitive(pick), false);
                // Direction changes also rotate the child alignSelf controls.
                refreshChoices.forEach(Runnable::run);
            });
            Runnable refresh = () -> {
                JsonElement current = draft.value(key);
                choices.refresh(draft.document(), key.node(), current == null ? null : current.getAsString());
            };
            refreshChoices.add(refresh);
            refresh.run();
            return;
        }
        EditText input = new EditText(context);
        HudEditorWidgets.styleInput(input);
        ShapeDrawable swatch = color ? InspectorControls.addColorPreview(widgets, row) : null;
        Runnable refresh = () -> {
            input.setTextColor(Theme.NORMAL_TEXT_COLOR);
            boolean inherited = draft.inherited(key);
            NodeDoc node = HudEditorSession.findNode(draft.document().root(), key.node());
            if (swatch != null) {
                if (node != null) {
                    InspectorControls.showColor(input, swatch, field, node.style().color(field), inherited);
                }
                return;
            }
            HudElementKind kind = node instanceof NodeDoc.LeafDoc leaf ? leaf.kind() : null;
            String hint = bg ? HudInspectorFields.backgroundPlaceholder(prop) : InspectorControls.placeholder(field, kind);
            Length length = node == null ? null : node.style().length(field);
            String text = length == null ? displayText(draft.value(key)) : HudInspectorFields.formatLength(length);
            InspectorControls.showInput(input, text, hint, inherited);
        };
        refresh.run();
        onSubmit(input, text -> {
            boolean ok;
            try {
                ok = commit(key, text.isBlank() ? null : parse(field, text), true);
            } catch (IllegalArgumentException badInput) {
                ok = false;
            }
            if (ok) refresh.run();
            else input.setTextColor(Theme.ERROR_TEXT_COLOR);
        });
        if (color) InspectorControls.addColorInput(row, input);
        else InspectorControls.addInput(row, caption, input);
        reset(row, key, refresh);
        if (field.equals("template")) parent.addView(HudInspectorFields.templateGuide(widgets), MATCH_PARENT, WRAP_CONTENT);
        if (field.equals("visibleWhen")) HudInspectorFields.addConditionGuide(widgets, parent);
    }

    private void addSize(LinearLayout header, Key key) {
        class Binding {
            final SizeControls controls = new SizeControls(widgets, header, key.key(),
                    field -> InspectorControls.caption(widgets, field, InspectorControls.title(field)),
                    input("value"), input("min"), input("max"));

            SizeDoc current() {
                NodeDoc node = HudEditorSession.findNode(draft.document().root(), key.node());
                if (node != null) {
                    return node.style().size(key.key(), SizeDoc.WRAP);
                } else {
                    return null;
                }
            }

            EditText input(String field) {
                EditText input = new EditText(parent.getContext());
                HudEditorWidgets.styleInput(input);
                onSubmit(input, raw -> {
                    if (field.equals("value") && raw.isBlank() && draft.child()) {
                        commit(key, null, false);
                    } else {
                        SizeDoc updated = SizeControls.edit(current(), field, raw);
                        if (updated != null) saveSize(updated, true);
                    }
                    refresh();
                });
                return input;
            }

            void saveSize(SizeDoc size, boolean explicit) {
                JsonElement value = !explicit && SizeDoc.WRAP.equals(size) && !draft.hasParentValue(key)
                        ? null : new HudLayoutJsonCodec().writeValue(size);
                commit(key, value, explicit);
            }

            void refresh() {
                SizeDoc size = current();
                if (size != null) {
                    controls.refresh(size, draft.inherited(key), key.node().equals(draft.document().root().id()));
                    controls.fixed.setVisibility(size.isFixed() ? View.VISIBLE : View.GONE);
                    controls.bounds.setVisibility(size.isFixed() ? View.GONE : View.VISIBLE);
                }
            }
        }
        var binding = new Binding();
        var controls = binding.controls;
        parent.addView(controls.fixed, widgets.toolbarRowParams());
        parent.addView(controls.bounds, widgets.toolbarRowParams());
        if (key.node().equals(draft.document().root().id())) refreshRootSizes.add(binding::refresh);
        controls.onModeSelected((choice, index) -> {
            binding.saveSize(controls.switchMode(key.node(), binding.current(), choice), false);
            binding.refresh();
        });
        reset(header, key, binding::refresh);
        binding.refresh();
    }

    static void onSubmit(EditText input, java.util.function.Consumer<String> submit) {
        input.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEY_ENTER || event.getAction() != KeyEvent.ACTION_DOWN) return false;
            input.clearFocus();
            return true;
        });
        input.setOnFocusChangeListener((v, focused) -> {
            String text = input.getText().toString();
            if (focused) input.setTag(text);
            else if (!text.equals(input.getTag())) submit.accept(text);
        });
    }

    private void addFour(LinearLayout row, Key key) {
        var context = parent.getContext();
        boolean radius = key.key().equals("radius");
        var mode = radius ? InspectorControls.addBar(row, "radius", InspectorControls.options("radius"), false) : null;
        EditText[] fields = new EditText[4];
        Arrays.setAll(fields, i -> {
            var input = new EditText(context);
            HudEditorWidgets.styleInput(input);
            return input;
        });
        var control = new InspectorControls.FourInputs(context, fields, radius);
        parent.addView(control, MATCH_PARENT, WRAP_CONTENT);
        class Binding {
            StyleDoc style() {
                NodeDoc node = HudEditorSession.findNode(draft.document().root(), key.node());
                if (node == null) {
                    throw new IllegalStateException("Cannot find current node");
                }
                return node.style();
            }

            void refresh() {
                var style = style();
                boolean auto = radius && style.radius() instanceof RadiusDoc.Auto;
                if (radius) mode.setSelectedIndex(auto ? 0 : 1, false);
                control.setVisibility(auto ? View.GONE : View.VISIBLE);
                if (auto) return;
                control.refresh(key.node(), key.key(), style, draft.inherited(key), -1);
            }

            void submit(int index, String raw) {
                if (raw.isBlank() && draft.child()) {
                    commit(key, null, false);
                } else {
                    var updated = HudInspectorFields.editFour(key.key(), style(), index, raw, control.linked());
                    if (updated != null) {
                        var value = new HudLayoutJsonCodec().writeValue(updated.values().get(key.key()));
                        commit(key, value, true);
                    }
                }
                refresh();
            }
        }
        var binding = new Binding();
        binding.refresh();
        if (radius) mode.setOnItemSelectedListener((pick, index) -> {
            JsonElement value = index == 0 ? (draft.hasParentValue(key) ? new JsonPrimitive("auto") : null)
                    : new JsonPrimitive(5);
            commit(key, value, false);
            binding.refresh();
        });
        for (int i = 0; i < fields.length; i++) {
            int index = i;
            onSubmit(fields[i], text -> binding.submit(index, text));
        }
        reset(row, key, binding::refresh);
    }

    private void reset(LinearLayout row, Key key, Runnable refresh) {
        if (!draft.child()) return;
        var button = widgets.iconButton("rotate_ccw", tr("reset"), v -> {
            if (commit(key, null, false)) refresh.run();
        });
        row.addView(button);
    }

    private static double number(JsonObject entry, String name, double fallback) {
        JsonElement n = entry.get(name);
        return n != null && n.isJsonPrimitive() && n.getAsJsonPrimitive().isNumber() ? n.getAsDouble() : fallback;
    }

    static String displayText(JsonElement value) {
        if (value == null) return "";
        if (value.isJsonPrimitive()) return value.getAsString();
        if (value.isJsonArray()) {
            StringJoiner out = new StringJoiner(", ", "[", "]");
            for (var item : value.getAsJsonArray()) out.add(item.getAsString());
            return out.toString();
        }
        return value.toString();
    }

    static JsonElement parse(String key, String text) {
        if (key.equals("scale") || key.startsWith("background.") || Objects.requireNonNull(StyleProps.byName(key)).kind() == StyleProps.Kind.NUMBER) {
            float n = Float.parseFloat(text);
            if (!Float.isFinite(n) || (key.equals("scale") && n <= 0)) throw new IllegalArgumentException();
            return new JsonPrimitive(n);
        }
        if (Set.of("radius", "padding", "margin").contains(key) && text.contains(",")) {
            JsonArray array = new JsonArray();
            for (String token : text.replace("[", "").replace("]", "").replace("\"", "").split(","))
                array.add(token.strip());
            return array;
        }
        return new JsonPrimitive(text);
    }
}
