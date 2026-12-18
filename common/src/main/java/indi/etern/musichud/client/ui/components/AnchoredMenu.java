package indi.etern.musichud.client.ui.components;

import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.ObjectAnimator;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.ui.Theme;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.PopupWindow;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import org.jetbrains.annotations.NotNull;

import static icyllis.modernui.view.ViewGroup.LayoutParams.*;

public final class AnchoredMenu {
    private final View anchor;
    private final LinearLayout content;
    private final PopupWindow popup;
    private ObjectAnimator fade;
    private boolean closing;
    private Runnable selection;

    public AnchoredMenu(View anchor) {
        this.anchor = anchor;
        content = new LinearLayout(anchor.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = anchor.dp(5);
        PanelStyle.applyDynamically(content, anchor.dp(8),
                new InsetBackgroundFactory.Padding(pad, pad, pad, pad),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        popup = new PopupWindow(anchor.getContext()) {
            @Override
            public void dismiss() {
                if (closing || !isShowing()) return;
                closing = true;
                fadeTo(0f, 110);
                fade.addListener(new AnimatorListener() {
                    @Override
                    public void onAnimationEnd(@NotNull Animator animator) {
                        finishDismiss();
                    }
                });
                fade.start();
            }

            private void finishDismiss() {
                fade = null;
                super.dismiss();
                Runnable action = selection;
                selection = null;
                if (action != null) action.run();
            }
        };
        popup.setContentView(content);
        popup.setWidth(anchor.dp(196));
        // Keep the blurred surface attached at its final alpha until the window is removed.
        popup.setEnterTransition(null);
        popup.setExitTransition(null);
        popup.setHeight(WRAP_CONTENT);
        popup.setFocusable(true);
        popup.setOutsideTouchable(true);
    }

    public AnchoredMenu item(CharSequence label, Runnable action) {
        TextView button = new TextView(anchor.getContext());
        button.setTextSize(Theme.TEXT_SIZE_NORMAL);
        button.setTextColor(Theme.NORMAL_TEXT_COLOR);
        button.setMinimumHeight(anchor.dp(34));
        InsetBackgroundFactory.builder().cornerRadius(anchor.dp(6)).inset(anchor.dp(1))
                .backgroundColor(Theme.GHOST_BUTTON_STATES).build().applyBackgroundTo(button);
        button.setPadding(anchor.dp(10), anchor.dp(5), anchor.dp(10), anchor.dp(5));
        button.setText(label);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setOnClickListener(v -> {
            if (closing) return;
            selection = action;
            popup.dismiss();
        });
        content.addView(button, MATCH_PARENT, WRAP_CONTENT);
        return this;
    }

    private void fadeTo(float alpha, int duration) {
        if (fade != null) fade.cancel();
        fade = ObjectAnimator.ofFloat(content, View.ALPHA, content.getAlpha(), alpha);
        fade.setDuration(duration);
        fade.setInterpolator(Easing.EASE_OUT_QUAD);
    }

    public void show() {
        if (!anchor.isAttachedToWindow() || popup.isShowing()) return;
        closing = false;
        content.setAlpha(0f);
        popup.showAsDropDown(anchor, 0, anchor.dp(4), Gravity.END);
        fadeTo(1f, 150);
        fade.start();
    }
}
