package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.components.buttons.ToggleIconButton;
import indi.etern.musichud.client.ui.hud.layout.*;
import indi.etern.musichud.client.ui.hud.layout.doc.*;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class InspectorControls {
    private static final String ICONS = "/assets/music_hud/textures/gui/icons/";

    private InspectorControls() {
    }

    static String propertyKey(String key) {
        return MusicHud.MOD_ID + ".config.layout.property." + key;
    }

    static String title(String key) {
        return I18n.get(propertyKey(key));
    }

    static TextView caption(HudEditorWidgets widgets, String key, String text) {
        TextView label = widgets.labelView(text);
        attachHint(label, key);
        return label;
    }

    static void attachHint(TextView label, String key) {
        String hint = propertyKey(key + ".hint");
        String field = key.equals("fluid") ? "background" : key;
        if (Language.getInstance().has(hint)) {
            var icon = ImageUtils.getImageFromResource(ICONS + "info.png");
            if (icon != null) {
                var caption = new SpannableString(label.getText() + "  \uFFFC");
                caption.setSpan(ImageUtils.getIconSpan(icon, 0.7f), caption.length() - 1, caption.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label.setText(caption);
            }
            Tooltip.attach(label, field + "\n" + I18n.get(hint));
        } else {
            Tooltip.attach(label, field);
        }
    }

    static String placeholder(String field, HudElementKind kind) {
        return switch (field) {
            case "fontSize" -> kind == null ? "" : HudInspectorFields.trim(kind.defaultFontSize());
            case "gap", "grow", "shrink", "aspectRatio" -> "0";
            case "subFontSize" -> "5";
            case "lineSpacing" -> "2";
            case "scale" -> "1";
            default -> "";
        };
    }

    static void addInput(LinearLayout row, TextView caption, EditText input) {
        row.addView(caption, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.45f));
        row.addView(input, new LinearLayout.LayoutParams(0, row.dp(30), 0.55f));
    }

    static void addColorInput(LinearLayout row, EditText input) {
        row.addView(input, row.dp(96), row.dp(30));
    }

    static void showInput(EditText input, String text, String hint, boolean inherited) {
        input.setHint(inherited ? PresetBrowser.tr("inherit", text.isEmpty() ? hint : text) : hint);
        if (inherited) text = "";
        if (!text.contentEquals(input.getText())) input.setText(text);
    }

    static int colorFallback(String key) {
        return switch (key) {
            case "lyricsColor", "lyricsTranslationColor" -> Theme.HUD_FADE_COLOR;
            case "lyricsHighlightColor" -> Theme.HUD_EMPHASIZE_COLOR;
            default -> Theme.NORMAL_TEXT_COLOR;
        };
    }

    static ShapeDrawable addColorPreview(HudEditorWidgets widgets, LinearLayout row) {
        ShapeDrawable swatch = new ShapeDrawable();
        swatch.setCornerRadius(widgets.dp(4));
        swatch.setStroke(widgets.dp(1), 0x60FFFFFF);
        View preview = new View(widgets.getContext());
        preview.setBackground(swatch);
        var params = new LinearLayout.LayoutParams(widgets.dp(16), widgets.dp(16));
        params.setMargins(0, 0, widgets.dp(5), 0);
        row.addView(preview, params);
        return swatch;
    }

    static void showColor(EditText input, ShapeDrawable swatch, String key, ColorDoc color, boolean inherited) {
        int value = color == null ? colorFallback(key) : color.value();
        swatch.setColor(value);
        showInput(input, ColorDoc.format(value), "#AARRGGBB", inherited);
    }

    static ToggleIconButton addToggle(HudEditorWidgets widgets, LinearLayout row, String key) {
        var button = switch (key) {
            case "visible" -> toggle(widgets.getContext(), "eye", "eye_off", "disable", "enable");
            case "marquee" -> toggle(widgets.getContext(), "move_horizontal", "type", "disable", "enable");
            case "fluid", "background" -> toggle(widgets.getContext(), "layers", "square", "disable", "enable");
            default -> throw new IllegalArgumentException(key);
        };
        widgets.ghostBackground.applyBackgroundTo(button);
        row.addView(button, HudEditorWidgets.actionParams(button,
                widgets.dp(SegmentedBar.COMPACT_WIDTH_DP), widgets.dp(SegmentedBar.COMPACT_HEIGHT_DP)));
        return button;
    }

    static void showToggle(ToggleIconButton button, boolean enabled) {
        button.setChecked(enabled);
        button.setImageAlpha(enabled ? 1f : 0.55f);
    }

    static String[] options(String key) {
        Enum<?>[] values = switch (key) {
            case "direction" -> FlexDirection.values();
            case "alignItems" -> AlignItems.values();
            case "alignSelf" -> AlignSelf.values();
            case "justifyContent" -> JustifyContent.values();
            case "textAlign" -> TextAlign.values();
            default -> null;
        };
        if ("radius".equals(key)) return new String[]{"auto", "manual"};
        return values == null ? null : Arrays.stream(values)
                .map(value -> value.name().toLowerCase(Locale.ROOT)).toArray(String[]::new);
    }

    static boolean vertical(String key, HudLayoutDocument document, String node) {
        String owner = key.equals("alignSelf") ? HudLayoutEdits.parentOf(document, node) : node;
        boolean column = owner != null && HudEditorSession.findNode(document.root(), owner) instanceof NodeDoc.BoxDoc box
                && box.direction() == FlexDirection.COLUMN;
        return key.equals("justifyContent") == column;
    }

    static SegmentedBar addBar(LinearLayout row, String key, String[] options, boolean vertical) {
        var bar = choices(row.getContext(), key, options, vertical);
        row.addView(bar, HudEditorWidgets.actionParams(bar,
                row.dp(SegmentedBar.COMPACT_WIDTH_DP) * options.length, row.dp(SegmentedBar.COMPACT_HEIGHT_DP)));
        return bar;
    }

    static final class ChoiceField {
        private final String key;
        private final String[] options;
        private final SegmentedBar horizontal, vertical;

        ChoiceField(LinearLayout row, String key, Consumer<String> pick) {
            this.key = key;
            options = options(key);
            horizontal = addBar(row, key, options, false);
            horizontal.setOnItemSelectedListener((value, index) -> pick.accept(value));
            if (key.equals("alignItems") || key.equals("alignSelf") || key.equals("justifyContent")) {
                vertical = addBar(row, key, options, true);
                vertical.setOnItemSelectedListener((value, index) -> pick.accept(value));
                vertical.setVisibility(View.GONE);
            } else vertical = null;
        }

        void refresh(HudLayoutDocument doc, String node, String value) {
            boolean rotated = vertical != null && vertical(key, doc, node);
            horizontal.setVisibility(rotated ? View.GONE : View.VISIBLE);
            if (vertical != null) vertical.setVisibility(rotated ? View.VISIBLE : View.GONE);
            int index = Arrays.asList(options).indexOf(value);
            (rotated ? vertical : horizontal).setSelectedIndex(Math.max(0, index), false);
        }
    }

    static ToggleIconButton toggle(Context context, String on, String off, String onHint, String offHint) {
        return new ToggleIconButton(context, new ToggleIconButton.Appearance(
                () -> title(onHint), () -> title(offHint),
                () -> ImageUtils.getImageFromResource(ICONS + on + ".png"),
                () -> ImageUtils.getImageFromResource(ICONS + off + ".png")), false, 18, 18);
    }

    static SegmentedBar choices(Context context, String key, String[] options, boolean vertical) {
        SegmentedBar bar = new SegmentedBar(context, true);
        String axis = vertical ? "vertical" : "horizontal";
        for (String option : options) {
            String icon = switch (option) {
                case "row" -> "layout_arrow_right";
                case "column" -> "layout_arrow_down";
                case "auto" -> "circle_dashed";
                case "fixed" -> "lock";
                case "manual" -> "radius";
                case "wrap" -> "fold_" + axis;
                case "match" -> "unfold_" + axis;
                case "left", "right" -> "align_" + option;
                case "center" -> key.equals("textAlign") ? "align_center" : "align_" + axis + "_justify_center";
                case "start", "end" -> "align_" + axis + "_justify_" + option;
                case "stretch" -> "stretch_" + axis;
                default -> throw new IllegalArgumentException(option);
            };
            bar.addItem(new SegmentedBar.Item(option, null, ICONS + icon + ".png", title(option)));
        }
        return bar;
    }

    static final class FourInputs extends LinearLayout {
        private static final int PREVIEW_HEIGHT_DP = 30;
        private final ToggleIconButton link;
        private final ShapeDrawable outline = new ShapeDrawable();
        private final EditText[] fields;
        private String owner;

        FourInputs(Context context, EditText[] fields, boolean corners) {
            super(context);
            this.fields = fields;
            setGravity(Gravity.CENTER);
            setOrientation(HORIZONTAL);
            setPadding(0, dp(4), 0, dp(4));
            link = toggle(context, "link", "unlink", "unlink", "link");
            InsetBackgroundFactory.builder().backgroundColor(Theme.GHOST_BUTTON_STATES)
                    .cornerRadius(dp(6)).inset(dp(1)).build().applyBackgroundTo(link);
            // Keep the radius preview independent of the button surface.
            outline.setColor(0);
            outline.setCornerRadius(dp(6));
            outline.setStroke(dp(1), 0x48FFFFFF);
            link.setForeground(outline);
            link.setOnClickListener(view -> link.setImageAlpha(link.isChecked() ? 1f : 0.6f));
            link.setImageAlpha(0.6f);
            for (EditText field : fields) {
                field.setGravity(Gravity.CENTER);
            }
            if (corners) {
                String[] labels = {"tl", "tr", "br", "bl"};
                for (int index = 0; index < fields.length; index++) {
                    Tooltip.attach(fields[index], title(labels[index]));
                }
                addView(pair(fields[0], fields[3]), new LayoutParams(dp(64), WRAP_CONTENT));
                addView(link, centerParams());
                addView(pair(fields[1], fields[2]), new LayoutParams(dp(64), WRAP_CONTENT));
            } else {
                addView(fields[0], fieldParams());
                LinearLayout middle = new LinearLayout(context);
                middle.setOrientation(VERTICAL);
                middle.setGravity(Gravity.CENTER);
                middle.addView(fields[1], fieldParams());
                middle.addView(link, centerParams());
                middle.addView(fields[3], fieldParams());
                addView(middle, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                addView(fields[2], fieldParams());
            }
        }

        private LayoutParams fieldParams() {
            return new LayoutParams(dp(64), dp(26));
        }

        private LayoutParams centerParams() {
            LayoutParams params = new LayoutParams(dp(PREVIEW_HEIGHT_DP), dp(PREVIEW_HEIGHT_DP));
            params.setMargins(dp(10), dp(5), dp(10), dp(5));
            return params;
        }

        private LinearLayout pair(EditText top, EditText bottom) {
            LinearLayout pair = new LinearLayout(getContext());
            pair.setOrientation(VERTICAL);
            pair.addView(top, fieldParams());
            LayoutParams lower = fieldParams();
            lower.setMargins(0, dp(6), 0, 0);
            pair.addView(bottom, lower);
            return pair;
        }

        boolean linked() {
            return link.isChecked();
        }

        void refresh(String id, String field, StyleDoc style, boolean inherited, int editing) {
            String[] values = HudInspectorFields.fourValues(field, style, this);
            if (!id.equals(owner)) {
                owner = id;
                link.setChecked(false);
                link.setImageAlpha(0.6f);
            }
            for (int index = 0; index < fields.length; index++) {
                if (index != editing) showInput(fields[index], values[index], "0", inherited);
            }
        }

        private float previewRadius(RadiusDoc.Value corner) {
            float height = dp(PREVIEW_HEIGHT_DP);
            return Math.min(height / 2f, corner.resolve(height / PREVIEW_HEIGHT_DP, height));
        }

        void setCorners(RadiusDoc.Value[] corners) {
            outline.setCornerRadii(previewRadius(corners[0]), previewRadius(corners[1]),
                    previewRadius(corners[2]), previewRadius(corners[3]));
        }
    }
}
