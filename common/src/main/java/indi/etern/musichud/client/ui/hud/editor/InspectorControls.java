package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.LinearLayout;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.components.buttons.ToggleIconButton;
import indi.etern.musichud.client.ui.hud.layout.doc.RadiusDoc;
import indi.etern.musichud.client.utils.image.ImageUtils;
import net.minecraft.client.resources.language.I18n;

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

    static ToggleIconButton toggle(Context context, String on, String off, String onHint, String offHint) {
        return new ToggleIconButton(context, new ToggleIconButton.Appearance(
                () -> title(onHint), () -> title(offHint),
                () -> ImageUtils.getImageFromResource(ICONS + on + ".png"),
                () -> ImageUtils.getImageFromResource(ICONS + off + ".png")));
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
        private static final int PREVIEW_HEIGHT_DP = 32;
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
            outline.setColor(0x12FFFFFF);
            outline.setCornerRadius(dp(6));
            outline.setStroke(dp(1), 0x48FFFFFF);
            link.setBackground(outline);
            link.setOnClickListener(view -> link.setAlpha(link.isChecked() ? 1f : 0.6f));
            link.setAlpha(0.6f);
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
            LayoutParams params = new LayoutParams(dp(48), dp(PREVIEW_HEIGHT_DP));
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

        void refresh(String id, String[] values, int editing) {
            if (!id.equals(owner)) {
                owner = id;
                link.setChecked(false);
                link.setAlpha(0.6f);
            }
            for (int index = 0; index < fields.length; index++) {
                if (index != editing && !values[index].contentEquals(fields[index].getText())) {
                    fields[index].setText(values[index]);
                }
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
