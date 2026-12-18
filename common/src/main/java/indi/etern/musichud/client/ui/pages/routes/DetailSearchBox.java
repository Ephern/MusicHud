package indi.etern.musichud.client.ui.pages.routes;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.text.Editable;
import icyllis.modernui.text.TextWatcher;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import net.minecraft.client.resources.language.I18n;

import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

final class DetailSearchBox extends LinearLayout {
    private final EditText input;
    private final ImageButton action;
    private boolean restoring;
    private boolean hasText;

    DetailSearchBox(Context context, Consumer<String> changed) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        PanelStyle.applyDynamically(this, dp(16),
                new InsetBackgroundFactory.Padding(dp(2), dp(2), dp(2), dp(2)),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        input = new EditText(context, null, R.attr.editTextStyle);
        input.setTextAlignment(TEXT_ALIGNMENT_TEXT_START);
        input.setSingleLine();
        input.setTextSize(Theme.TEXT_SIZE_LARGE);
        input.setHint(I18n.get(MusicHud.MOD_ID + ".button.searchMusic"));
        addView(input, new LayoutParams(0, MATCH_PARENT, 1));
        action = new ImageButton(context);
        action.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        InsetBackgroundFactory.builder().inset(dp(1)).cornerRadius(dp(14)).build().applyBackgroundTo(action);
        addView(action, new LayoutParams(dp(40), dp(40)));
        updateAction();
        action.setOnClickListener(v -> {
            if (hasText) input.setText("");
            input.requestFocus();
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (hasText == s.isEmpty()) {
                    hasText = !s.isEmpty();
                    updateAction();
                }
                if (!restoring) changed.accept(s.toString());
            }
        });
    }

    void restore(String query) {
        restoring = true;
        input.setText(query);
        input.setSelection(query.length());
        restoring = false;
    }

    private void updateAction() {
        String icon = hasText ? "x" : "search";
        Image image = ImageUtils.getImageFromResource("/assets/music_hud/textures/gui/icons/" + icon + ".png");
        if (image != null) {
            action.setImageDrawable(new ScaledImageDrawable(getContext().getResources(), image, dp(16), dp(16)));
        }
        Tooltip.attach(action, I18n.get(MusicHud.MOD_ID + (hasText ? ".button.clearFilter" : ".button.searchMusic")));
    }
}
