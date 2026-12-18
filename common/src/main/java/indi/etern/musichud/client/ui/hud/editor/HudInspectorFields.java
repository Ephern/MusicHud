package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.ValueAnimator;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.text.Editable;
import icyllis.modernui.text.TextWatcher;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.KeyEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.buttons.ToggleIconButton;
import indi.etern.musichud.client.ui.hud.layout.*;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.ui.render.FluidBackgroundSettings;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.interfaces.ClientConfig;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static indi.etern.musichud.client.ui.hud.editor.HudInspectorPanel.*;
import static indi.etern.musichud.client.ui.hud.editor.InspectorControls.title;

final class HudInspectorFields {

    private final HudInspectorPanel panel;
    private final HudEditorWidgets widgets;
    private final HudEditorSession session;

    HudInspectorFields(HudInspectorPanel panel, HudEditorWidgets widgets, HudEditorSession session) {
        this.panel = panel;
        this.widgets = widgets;
        this.session = session;
    }

    private final Map<LinearLayout, String> pinnable = new HashMap<>();

    Runnable bindPin(View view, Runnable refresh) {
        //noinspection SuspiciousMethodCalls
        String field = pinnable.remove(view);
        if (field == null) return refresh;
        LinearLayout row = (LinearLayout) view;
        ToggleIconButton pin = InspectorControls.toggle(widgets.getContext(), "pin", "pin_off", "unpin", "pin");
        ToggleIconButton link = InspectorControls.toggle(widgets.getContext(), "link", "link", "inheritedPin", "inheritedPin");
        widgets.ghostBackground.applyBackgroundTo(pin);
        link.setClickable(false);
        row.addView(link, new LinearLayout.LayoutParams(widgets.dp(22), widgets.dp(30)));
        row.addView(pin, HudEditorWidgets.actionParams(pin, widgets.dp(30), widgets.dp(30)));
        class Binding {
            ValueAnimator animator;

            void setIconAlpha(float alpha) {
                pin.setImageAlpha(alpha);
                link.setImageAlpha(alpha);
            }

            void sync(boolean animate) {
                PresetDraft.Key key = session.key(field);
                boolean checked = session.preset.pinned(key);
                link.setVisibility(session.preset.inheritedPin(key) ? View.VISIBLE : View.GONE);
                pin.setChecked(checked);
                if (animator != null) animator.cancel();
                float start = pin.getImageAlpha();
                float target = checked ? 0.85f : 0.5f;
                if (!animate || start == target) {
                    setIconAlpha(target);
                    return;
                }
                animator = ValueAnimator.ofFloat(0f, 1f);
                animator.setDuration(150);
                animator.setInterpolator(Easing.EASE_OUT_QUAD);
                animator.addUpdateListener(a -> setIconAlpha(start + (target - start) * a.getAnimatedFraction()));
                animator.start();
            }
        }
        Binding binding = new Binding();
        pin.setOnClickListener(v -> {
            session.togglePin(session.key(field));
            binding.sync(true);
        });
        return () -> {
            refresh.run();
            binding.sync(false);
        };
    }

    void build() {
        addTextField("scale", InspectorControls.placeholder("scale", null), () -> trim(session.draft.scale()), session::setScale,
                target -> session.selectedId.equals(session.draft.root().id()));
        addIdField();
        addReadOnlyRow("id", () -> session.selectedId, target -> session.locked() && (target.box() || target.text()));
        addReadOnlyRow("id", () -> session.selectedId == null ? "" : session.selectedId,
                target -> !target.box() && !target.text());
        addReadOnlyRow("kind", () -> {
            HudElementKind kind = session.currentKind();
            return kind == null ? "" : kind.id();
        }, target -> !target.box());
        addChoices("direction",
                () -> session.currentDirection(session.selectedId),
                raw -> {
                    if (session.selectedId != null) {
                        session.applyEdit(HudLayoutEdits.setDirection(session.draft, session.selectedId,
                                "row".equals(raw) ? FlexDirection.ROW : FlexDirection.COLUMN));
                    }
                },
                SHOW_BOX);
        addToggle("visible", () -> session.currentStyle().bool("visible", true),
                enabled -> session.editStyle(style -> enabled && !session.locked() ? style.without("visible") : style.with("visible", enabled)),
                SHOW_ALWAYS);
        addCurrentStateRow();

        panel.addSection("size", SHOW_ALWAYS);
        addSizeField("width");
        addSizeField("height");

        panel.addSection("spacing", SHOW_ALWAYS);
        SegmentedBar spacing = new SegmentedBar(widgets.getContext(), true);
        spacing.addItem(new SegmentedBar.Item("padding", title("padding"), null, "padding"));
        spacing.addItem(new SegmentedBar.Item("margin", title("margin"), null, "margin"));
        spacing.setOnItemSelectedListener((key, index) -> panel.updateInspector());
        panel.registerInspectorRow(spacing, new LinearLayout.LayoutParams(MATCH_PARENT, widgets.dp(SegmentedBar.COMPACT_HEIGHT_DP)), SHOW_BOX, () -> {});
        addFourInputs("padding", target -> target.box() && spacing.getSelectedIndex() == 0);
        addFourInputs("margin", target -> !target.box() || spacing.getSelectedIndex() == 1);
        addLengthField("gap", SHOW_BOX);

        panel.addSection("flex", SHOW_ALWAYS);
        addNumberField("grow", SHOW_ALWAYS);
        addNumberField("shrink", SHOW_ALWAYS);
        addNumberField("aspectRatio", SHOW_ALWAYS);
        addEnumField("alignItems", "alignItems", AlignItems.class, AlignItems.START, SHOW_BOX);
        addEnumField("justifyContent", "justifyContent", JustifyContent.class,
                JustifyContent.START, SHOW_BOX);
        addEnumField("alignSelf", "alignSelf", AlignSelf.class, AlignSelf.AUTO, SHOW_ALWAYS);

        panel.addSection("appearance", SHOW_ALWAYS);
        addRadiusField(target -> target.box() || target.kind().supportsRadius());
        addTemplateField(SHOW_TEXT);
        addEnumField("textAlign", "textAlign", TextAlign.class, TextAlign.LEFT, SHOW_TEXT);
        addColorField("textColor", SHOW_TEXT);
        addLengthField("fontSize", SHOW_FONT);
        addLengthField("subFontSize", SHOW_LYRICS);
        addLengthField("lineSpacing", SHOW_LYRICS);
        addColorField("lyricsColor", SHOW_LYRICS);
        addColorField("lyricsHighlightColor", SHOW_LYRICS);
        addColorField("lyricsTranslationColor", SHOW_LYRICS);

        panel.addSection("background", SHOW_BACKGROUND);
        addToggle("fluid", () -> session.currentStyle().background() != null,
                enabled -> {
                    if (enabled && session.preset.hasParentValue(session.key("fluid"))) {
                        session.editInput("fluid", "", () -> {});
                    } else {
                        session.editStyle(style -> enabled ? style.with("background", BackgroundDoc.DEFAULT)
                                : style.without("background"));
                    }
                }, SHOW_ALWAYS);
        addBackgroundGroup("fluidLayer", "mix", "darken", "vividnessMix");
        addBackgroundGroup("gameScene", "blur", "blackOverlay");

        panel.addSection("behavior", SHOW_ALWAYS);
        addToggle("marquee", () -> session.currentStyle().bool("marquee", true),
                enabled -> session.editStyle(style -> enabled && !session.locked() ? style.without("marquee") : style.with("marquee", enabled)),
                SHOW_TEXT);
        addVisibleWhenField(SHOW_ALWAYS);
        addConditionGuide(widgets, panel.inspectorContent);
    }

    private void setInspectorFieldText(EditText field, String text) {
        if (!text.contentEquals(field.getText())) {
            field.setText(text);
        }
    }

    private TextView propertyLabel(String key) {
        return InspectorControls.caption(widgets, key, title(key));
    }

    private void addTextField(String label, String placeholder,
                                  Supplier<String> current,
                                  Consumer<String> commit,
                                  Predicate<InspectorTarget> visible) {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        pinnable.put(row, label);
        EditText field = input(placeholder, raw -> session.editInput(label, raw, () -> commit.accept(raw)));
        InspectorControls.addInput(row, propertyLabel(label), field);
        panel.registerInspectorRow(row, rowParams(), visible, () -> {
            boolean inherit = session.preset.inherited(session.key(label));
            String value = current.get();
            String hint = label.equals("fontSize") ? InspectorControls.placeholder(label, session.currentKind()) : placeholder;
            InspectorControls.showInput(field, value, hint, inherit);
        });
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, widgets.dp(1), 0, widgets.dp(1));
        return params;
    }

    private EditText input(String placeholder, java.util.function.Consumer<String> commit) {
        EditText field = new EditText(widgets.getContext());
        HudEditorWidgets.styleInput(field);
        field.setHint(placeholder);
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!panel.inspectorUpdating) {
                    commit.accept(s.toString());
                }
            }
        });
        return field;
    }

    /** Box / text id editor: renames the node it is bound to, de-duplicating through a {@code _1} suffix. */
    private void addIdField() {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(propertyLabel("id"), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.4f));
        EditText field = new EditText(widgets.getContext());
        HudEditorWidgets.styleInput(field);
        field.setText(session.selectedId == null ? "" : session.selectedId);
        field.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEY_ENTER && event.getAction() == KeyEvent.ACTION_DOWN) {
                field.clearFocus();
                return true;
            }
            return false;
        });
        field.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus && !panel.inspectorUpdating && panel.inspectorIdBound != null) {
                String text = field.getText().toString();
                if (!text.equals(panel.inspectorIdBound)) {
                    session.commitRename(panel.inspectorIdBound, text);
                }
            }
        });
        row.addView(field, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.6f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, widgets.dp(1), 0, widgets.dp(1));
        panel.registerInspectorRow(row, params, target -> !session.locked() && (target.box() || target.text()), () -> {
            panel.inspectorIdBound = session.selectedId;
            setInspectorFieldText(field, session.selectedId == null ? "" : session.selectedId);
        });
    }

    private LinearLayout propertyRow(String key) {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        pinnable.put(row, key);
        row.addView(propertyLabel(key), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        if (!key.equals("width") && !key.equals("height")) {
            row.addView(new View(widgets.getContext()), new LinearLayout.LayoutParams(0, 1, 1f));
            return row;
        }
        TextView detail = widgets.labelView("");
        detail.setTextColor(Theme.TERTIARY_TEXT_COLOR);
        if ("width".equals(key)) {
            panel.measuredWidthLabel = detail;
        } else {
            panel.measuredHeightLabel = detail;
        }
        detail.setSingleLine(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
        params.setMargins(16, 0, 0, 0);
        row.addView(detail, params);
        return row;
    }

    private void addToggle(String key, java.util.function.BooleanSupplier current,
                           java.util.function.Consumer<Boolean> commit,
                           java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(key);
        var button = InspectorControls.addToggle(widgets, row, key);
        button.setOnClickListener(view -> {
            commit.accept(button.isChecked());
            panel.updateInspector();
        });
        panel.registerInspectorRow(row, rowParams(), visible,
                () -> InspectorControls.showToggle(button, current.getAsBoolean()));
    }

    private void addChoices(String key, java.util.function.Supplier<String> current,
                            java.util.function.Consumer<String> pick,
                            java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(key);
        var choices = new InspectorControls.ChoiceField(row, key, value -> {
            if (!panel.inspectorUpdating) {
                pick.accept(value);
                panel.updateInspector();
            }
        });
        panel.registerInspectorRow(row, rowParams(), visible,
                () -> choices.refresh(session.draft, session.selectedId, current.get()));
    }

    private void addColorField(String key, java.util.function.Predicate<InspectorTarget> visible) {
        LinearLayout row = propertyRow(key);
        ShapeDrawable swatch = InspectorControls.addColorPreview(widgets, row);
        EditText field = input("#AARRGGBB", raw -> session.editInput(key, raw, () -> session.editStyle(style -> {
            if (raw.isBlank()) {
                swatch.setColor(InspectorControls.colorFallback(key));
                return style.without(key);
            }
            ColorDoc parsed = ColorDoc.parse(raw);
            if (parsed == null) {
                return style;
            }
            swatch.setColor(parsed.value());
            return style.with(key, parsed);
        })));
        InspectorControls.addColorInput(row, field);
        panel.registerInspectorRow(row, rowParams(), visible, () -> {
            InspectorControls.showColor(field, swatch, key, session.currentStyle().color(key),
                    session.preset.inherited(session.key(key)));
        });
    }

    private void addTemplateField(Predicate<InspectorTarget> visible) {
        addTextField("template", "", () -> {
            String template = session.currentStyle().template();
            return template == null ? "" : template;
        }, raw -> session.editStyle(style -> raw.isEmpty()
                ? style.without("template") : style.with("template", raw)), visible);
        panel.registerInspectorRow(templateGuide(widgets), rowParams(), visible, () -> {});
    }

    static LinearLayout templateGuide(HudEditorWidgets widgets) {
        var guide = new LinearLayout(widgets.getContext());
        guide.setOrientation(LinearLayout.VERTICAL);
        var heading = widgets.labelView(title("template.available"));
        heading.setPadding(0, widgets.dp(8), 0, widgets.dp(2));
        guide.addView(heading, MATCH_PARENT, WRAP_CONTENT);
        int indent = widgets.dp(12);
        addGuideLine(widgets, guide, "{name}", PresetBrowser.tr("node.title"), indent);
        addGuideLine(widgets, guide, "{artists}", PresetBrowser.tr("node.artists"), indent);
        addGuideLine(widgets, guide, "{album}", I18n.get("music_hud.text.album"), indent);
        addGuideLine(widgets, guide, "{play_time}", PresetBrowser.tr("node.playTime"), indent);
        addGuideLine(widgets, guide, "{total_time}", PresetBrowser.tr("node.totalTime"), indent);
        addGuideLine(widgets, guide, "{remaining_time}", title("template.remainingTime"), indent);
        return guide;
    }

    private void addLengthField(String key,
                                    java.util.function.Predicate<InspectorTarget> visible) {
        addTextField(key, InspectorControls.placeholder(key, null), () -> {
            Length length = session.currentStyle().length(key);
            return length == null ? "" : formatLength(length);
        }, raw -> session.editStyle(style -> {
            if (raw.isBlank()) {
                return style.without(key);
            }
            Length parsed = Length.parse(raw);
            return parsed == null || !Float.isFinite(parsed.value()) ? style : style.with(key, parsed);
        }), visible);
    }

    private void addNumberField(String key,
                                Predicate<InspectorTarget> visible) {
        addTextField(key, InspectorControls.placeholder(key, null), () -> {
            StyleDoc style = session.currentStyle();
            return style.has(key) ? trim(style.number(key, 0)) : "";
        }, raw -> session.editStyle(style -> {
            if (raw.isBlank()) {
                return style.without(key);
            }
            try {
                float value = Float.parseFloat(raw.trim());
                return Float.isFinite(value) ? style.with(key, value) : style;
            } catch (NumberFormatException e) {
                return style;
            }
        }), visible);
    }

    static String[] fourValues(String key, StyleDoc style, InspectorControls.FourInputs control) {
        String[] values;
        if (key.equals("radius")) {
            RadiusDoc.Value[] corners = style.radius().values();
            values = Arrays.stream(corners).map(HudInspectorFields::formatCorner).toArray(String[]::new);
            control.setCorners(corners);
        } else {
            InsetsDoc insets = style.insets(key);
            values = new String[]{formatLength(insets.left()), formatLength(insets.top()),
                    formatLength(insets.right()), formatLength(insets.bottom())};
        }
        return values;
    }

    static StyleDoc editFour(String key, StyleDoc style, int index, String raw, boolean linked) {
        if (key.equals("radius")) {
            var parsed = RadiusDoc.Value.parse(raw.isBlank() ? "0" : raw);
            if (parsed == null) return null;
            var corners = style.radius().values();
            if (linked) Arrays.fill(corners, parsed);
            else corners[index] = parsed;
            return style.with(key, RadiusDoc.of(corners[0], corners[1], corners[2], corners[3]));
        }
        Length parsed = raw.isBlank() ? Length.ZERO : Length.parse(raw);
        if (parsed == null || !Float.isFinite(parsed.value())) return null;
        InsetsDoc insets = style.insets(key);
        Length[] values = {insets.left(), insets.top(), insets.right(), insets.bottom()};
        if (linked) Arrays.fill(values, parsed);
        else values[index] = parsed;
        return style.with(key, new InsetsDoc(values[0], values[1], values[2], values[3]));
    }

    private void addFourInputs(String key, Predicate<InspectorTarget> visible) {
        boolean radius = key.equals("radius");
        EditText[] fields = new EditText[4];
        class Binding {
            InspectorControls.FourInputs control;

            void refresh(int editing) {
                control.refresh(session.selectedId, key, session.currentStyle(),
                        session.preset.inherited(session.key(key)), editing);
            }

            void commit(int index, String raw) {
                if (raw.isBlank() && session.locked()) {
                    session.editInput(key, raw, () -> {});
                    panel.updateInspector();
                    return;
                }
                StyleDoc updated = editFour(key, session.currentStyle(), index, raw, control.linked());
                if (updated == null) return;
                session.editStyle(style -> updated);
                panel.inspectorUpdating = true;
                try {
                    refresh(index);
                } finally {
                    panel.inspectorUpdating = false;
                }
            }
        }
        Binding binding = new Binding();
        for (int index = 0; index < fields.length; index++) {
            int side = index;
            fields[index] = input("0", raw -> binding.commit(side, raw));
        }
        if (!radius) {
            LinearLayout header = propertyRow(key);
            panel.registerInspectorRow(header, rowParams(), visible, () -> {});
        }
        binding.control = new InspectorControls.FourInputs(widgets.getContext(), fields, radius);
        panel.registerInspectorRow(binding.control, rowParams(), visible, () -> binding.refresh(-1));
    }

    private void addSizeField(String key) {
        LinearLayout header = propertyRow(key);
        var controls = new SizeControls(widgets, header, key, this::propertyLabel,
                sizeInput(key, "value"), sizeInput(key, "min"), sizeInput(key, "max"));
        controls.onModeSelected((choice, index) -> {
            if (panel.inspectorUpdating) return;
            session.editStyle(style -> style.with(key,
                    controls.switchMode(session.selectedId, style.size(key, SizeDoc.WRAP), choice)));
            panel.updateInspector();
        });
        panel.registerInspectorRow(header, rowParams(), SHOW_ALWAYS,
                () -> controls.refresh(session.currentStyle().size(key, SizeDoc.WRAP), false,
                        session.selectedId.equals(session.draft.root().id())));
        panel.registerInspectorRow(controls.fixed, rowParams(),
                target -> session.currentStyle().size(key, SizeDoc.WRAP).isFixed(), () -> {});
        panel.registerInspectorRow(controls.bounds, rowParams(),
                target -> !session.currentStyle().size(key, SizeDoc.WRAP).isFixed(), () -> {});
    }

    private EditText sizeInput(String key, String field) {
        return input(field.equals("max") ? "auto" : "0", raw -> {
            if (field.equals("value") && raw.isBlank() && session.locked()) {
                session.editInput(key, raw, () -> {});
                return;
            }
            session.editStyle(style -> {
                var updated = SizeControls.edit(style.size(key, SizeDoc.WRAP), field, raw);
                return updated == null ? style : style.with(key, updated);
            });
        });
    }

    private <E extends Enum<E>> void addEnumField(String key, String label, Class<E> type, E fallback,
                                                  Predicate<InspectorTarget> visible) {
        addChoices(label,
                () -> session.currentStyle().choice(key, type, fallback).name().toLowerCase(Locale.ROOT),
                raw -> session.editStyle(style -> style.with(key, Enum.valueOf(type, raw.toUpperCase(Locale.ROOT)))),
                visible);
    }

    private void addRadiusField(Predicate<InspectorTarget> visible) {
        addChoices("radius",
                () -> session.currentStyle().radius() instanceof RadiusDoc.Auto ? "auto" : "manual",
                raw -> session.editStyle(style -> raw.equals("auto") ? style.without("radius")
                        : style.with("radius", new RadiusDoc.Fixed(Corners.all(5)))), visible);
        addFourInputs("radius", visible.and(target -> !(session.currentStyle().radius() instanceof RadiusDoc.Auto)));
    }

    private void addBackgroundGroup(String heading, String... fields) {
        TextView label = widgets.labelView(title(heading));
        label.setPadding(0, widgets.dp(8), 0, widgets.dp(4));
        panel.registerInspectorRow(label, rowParams(), SHOW_BACKGROUND_PARAMS, () -> {});
        for (String field : fields) addBackgroundNumber(field);
    }

    private void addBackgroundNumber(String key) {
        addTextField(key, backgroundPlaceholder(key), () -> {
            BackgroundDoc background = session.currentStyle().background();
            if (background == null) {
                return "";
            }
            float value = switch (key) {
                case "mix" -> background.mix();
                case "vividnessMix" -> background.vividnessMix();
                case "blackOverlay" -> background.blackOverlay();
                case "darken" -> background.darken();
                case "blur" -> background.blur();
                default -> -1f;
            };
            return value < 0 ? "" : trim(value);
        }, raw -> session.editStyle(style -> {
            BackgroundDoc background = style.background();
            if (background == null) {
                return style;
            }
            float value;
            try {
                value = raw.isBlank() ? -1f : Float.parseFloat(raw.trim());
            } catch (NumberFormatException e) {
                return style;
            }
            if (!Float.isFinite(value)) return style;
            BackgroundDoc updated = switch (key) {
                case "mix" -> background.withMix(value);
                case "vividnessMix" -> background.withVividnessMix(value);
                case "blackOverlay" -> background.withBlackOverlay(value);
                case "darken" -> background.withDarken(value);
                case "blur" -> background.withBlur(value);
                default -> background;
            };
            return style.with("background", updated);
        }), SHOW_BACKGROUND_PARAMS);
    }

    /** The value an empty background field falls back to; shown so the default is discoverable. */
    static String backgroundPlaceholder(String key) {
        ClientConfig config = ClientConfig.getInstance();
        return switch (key) {
            case "mix" -> trim((float) config.getHudBackgroundFluidOpacity());
            case "vividnessMix" -> "0";
            case "blackOverlay" -> trim((float) config.getHudBackgroundSamplingBlackOverlay());
            case "darken" -> trim(1f - FluidBackgroundSettings.BACKGROUND_OVERALL_BRIGHTNESS);
            case "blur" -> trim((float) config.getHudBackgroundBlurRadius());
            default -> "";
        };
    }

    private void addVisibleWhenField(Predicate<InspectorTarget> visible) {
        addTextField("visibleWhen", "", () -> {
            String value = session.currentStyle().text("visibleWhen");
            return value == null ? "" : value;
        }, raw -> session.editStyle(style -> raw.isBlank()
                ? style.without("visibleWhen") : style.with("visibleWhen", raw.trim())), visible);
    }

    static void addConditionGuide(HudEditorWidgets widgets, LinearLayout parent) {
        LinearLayout guide = new LinearLayout(widgets.getContext());
        guide.setOrientation(LinearLayout.VERTICAL);
        guide.setPadding(0, widgets.dp(8), 0, 0);
        addGuideLine(widgets, guide, title("conditions.purpose"), title("conditions.operators"), 0);
        TextView heading = widgets.labelView(title("conditions.available"));
        heading.setPadding(0, widgets.dp(8), 0, widgets.dp(2));
        guide.addView(heading, MATCH_PARENT, WRAP_CONTENT);
        for (String signal : List.of("nowPlaying", "lyrics", "title", "artists", "album", "playerHead", "statusIcon")) {
            addGuideLine(widgets, guide, signal, title("conditions." + signal), widgets.dp(12));
        }
        parent.addView(guide, MATCH_PARENT, WRAP_CONTENT);
    }

    private static void addGuideLine(HudEditorWidgets widgets, LinearLayout guide, String name, String description, int indent) {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(indent, widgets.dp(1), 0, widgets.dp(1));
        row.addView(widgets.labelView(name), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        row.addView(new View(widgets.getContext()), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView detail = widgets.labelView(description);
        detail.setTextColor(Theme.TERTIARY_TEXT_COLOR);
        detail.setGravity(Gravity.RIGHT);
        row.addView(detail, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        guide.addView(row, MATCH_PARENT, WRAP_CONTENT);
    }

    private void addReadOnlyRow(String key, Supplier<String> value,
                                Predicate<InspectorTarget> visible) {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView keyView = propertyLabel(key);
        TextView valueView = new TextView(widgets.getContext());
        valueView.setText(value.get());
        valueView.setTextSize(Theme.TEXT_SIZE_NORMAL);
        valueView.setTextColor(Theme.NORMAL_TEXT_COLOR);
        row.addView(keyView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.42f));
        row.addView(valueView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.58f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, widgets.dp(2), 0, widgets.dp(2));
        panel.registerInspectorRow(row, params, visible, () -> valueView.setText(value.get()));
    }

    private void addCurrentStateRow() {
        LinearLayout row = new LinearLayout(widgets.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView keyView = propertyLabel("state");
        panel.currentStateView = new TextView(widgets.getContext());
        panel.currentStateView.setTextSize(Theme.TEXT_SIZE_NORMAL);
        row.addView(keyView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.42f));
        row.addView(panel.currentStateView, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.58f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, widgets.dp(2), 0, widgets.dp(2));
        panel.registerInspectorRow(row, params, SHOW_ALWAYS, panel::updateCurrentState);
    }

    private static String formatCorner(RadiusDoc.Value corner) {
        return trim(corner.amount()) + (corner.percent() ? "%" : "");
    }

    static String formatLength(Length length) {
        return trim(length.value()) + (length.unit() == Length.Unit.PX ? "px" : "du");
    }

    static String trim(float value) {
        if (Float.isFinite(value) && Math.abs(value) >= 0.001f && Math.abs(value) < 10000f) {
            float rounded = Math.round(value * 10000f) / 10000f;
            if (Math.abs(rounded - value) <= Math.ulp(value)) {
                value = rounded;
            }
        }
        return value == Math.rint(value) ? Integer.toString((int) value) : Float.toString(value);
    }
}
