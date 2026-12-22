package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.widget.EditText;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.StagedLayoutTransition;
import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class HudEditorWidgets {
    static final String LANG = MusicHud.MOD_ID + ".config.layout.editor.";
    static final String ICON_DIR = "/assets/music_hud/textures/gui/icons/";
    static LayoutTransition editorTransition() {
        return StagedLayoutTransition.standard();
    }

    final View root;
    final InsetBackgroundFactory ghostBackground;

    public HudEditorWidgets(View root) {
        this.root = root;
        ghostBackground = InsetBackgroundFactory.builder()
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .inset(dp(1))
                .padding(new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)))
                .cornerRadius(dp(6))
                .build();
    }

    LinearLayout panelHeader(LinearLayout parent, String key, View leading) {
        LinearLayout row = toolbarRow(parent);
        if (leading != null) {
            row.addView(leading, new LinearLayout.LayoutParams(dp(30), dp(30)));
        }
        TextView title = new TextView(getContext());
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(I18n.get(LANG + key));
        title.setPadding(dp(4), 0, 0, 0);
        title.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title, new LinearLayout.LayoutParams(0, dp(32), 1f));
        return row;
    }

    public LinearLayout toolbarRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, toolbarRowParams());
        return row;
    }

    LinearLayout.LayoutParams toolbarRowParams() {
        var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.bottomMargin = dp(5);
        return params;
    }

    public static void styleOption(LinearLayout row) {
        // OptionRow defaults to 44dp. Match the adjacent segmented rows and their 5dp gap.
        row.setMinimumHeight(row.dp(30));
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof EditText input) {
                styleInput(input);
                input.getLayoutParams().height = input.dp(30);
            } else if (child instanceof TextView label) {
                label.setTextSize(Theme.TEXT_SIZE_NORMAL);
                label.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            }
        }
        if (row.getLayoutParams() instanceof LinearLayout.LayoutParams params)
            params.setMargins(0, 0, 0, row.dp(5));
    }

    public static void styleInput(EditText input) {
        input.setSingleLine(true);
        input.setTextSize(Theme.TEXT_SIZE_NORMAL);
        input.setTextColor(Theme.NORMAL_TEXT_COLOR);
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        InsetBackgroundFactory.builder()
                .backgroundColor(Theme.INPUT_STATES)
                .strokeWidth(input.dp(1)).strokeColor(0x20FFFFFF)
                .cornerRadius(input.dp(6)).build().applyBackgroundTo(input);
        input.setPadding(input.dp(6), 0, input.dp(6), 0);
        input.setMinimumHeight(input.dp(30));
    }

    public TextView category(String label) {
        TextView title = labelView(label);
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        title.setPadding(0, dp(8), 0, dp(6));
        return title;
    }

    public TextView labelView(String label) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        return view;
    }

    TextView textButton(Context context, String text, InsetBackgroundFactory ghost) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(Theme.NORMAL_TEXT_COLOR);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setPadding(dp(12), 0, dp(12), 0);
        ghost.applyBackgroundTo(view);
        return view;
    }

    /** Keep row actions flush with the right edge, with spacing only before each action. */
    public static LinearLayout.LayoutParams actionParams(View action, int width, int height) {
        var params = new LinearLayout.LayoutParams(width, height);
        params.leftMargin = action.dp(4);
        return params;
    }

    ImageButton iconButton(String iconName, String tooltip, View.OnClickListener action) {
        return iconButton(iconName, tooltip, 1f, action);
    }

    ImageButton iconButton(String iconName, String tooltip, float iconAlpha, View.OnClickListener action) {
        ImageButton button = new ImageButton(getContext());
        ghostBackground.applyBackgroundTo(button);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageDrawable(ImageUtils.getIconDrawable(getContext(), ICON_DIR + iconName + ".png", dp(16), iconAlpha));
        button.setLayoutParams(actionParams(button, dp(30), dp(30)));
        if (tooltip != null && !tooltip.isBlank()) {
            Tooltip.attach(button, tooltip);
        }
        button.setOnClickListener(action);
        return button;
    }

    TextView chip(String label, Runnable action) {
        TextView view = textButton(getContext(), label, ghostBackground);
        view.setPadding(dp(7), 0, dp(7), 0);
        view.setLayoutParams(actionParams(view, WRAP_CONTENT, dp(30)));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    Context getContext() {
        return root.getContext();
    }

    int dp(int value) {
        return root.dp(value);
    }
}
