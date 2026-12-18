package indi.etern.musichud.client.ui.components;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.PopupWindow;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import indi.etern.musichud.client.utils.ui.SpringInterpolator;
import org.jetbrains.annotations.NotNull;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class AnchoredMenu {
    private static final int SHOW_DURATION = 150;
    private static final int HIDE_DURATION = 100;
    private static final float SHOW_SCALE_FROM = 0.95f;
    private final SpringInterpolator SHOW_INTERPOLATOR = new SpringInterpolator(SHOW_DURATION, 1);
    private final SpringInterpolator HIDE_INTERPOLATOR = new SpringInterpolator(HIDE_DURATION, 1);

    private final View anchor;
    private final ScrollView panel;
    private final LinearLayout content;
    private final PopupWindow popup;
    private AnimatorSet animation;
    private boolean closing;
    private Runnable selection;

    public AnchoredMenu(View anchor) {
        this.anchor = anchor;
        content = new LinearLayout(anchor.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        panel = new ScrollView(anchor.getContext());
        panel.addView(content, MATCH_PARENT, WRAP_CONTENT);
        int pad = anchor.dp(5);
        PanelStyle.applyDynamically(panel, anchor.dp(8),
                new InsetBackgroundFactory.Padding(pad, pad, pad, pad),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
        popup = new PopupWindow(anchor.getContext()) {
            @Override
            public void dismiss() {
                if (closing || !isShowing()) return;
                closing = true;
                animation = createAnimation(false);
                animation.addListener(new AnimatorListener() {
                    @Override
                    public void onAnimationEnd(@NotNull Animator animator) {
                        finishDismiss();
                    }
                });
                animation.start();
            }

            private void finishDismiss() {
                animation = null;
                super.dismiss();
                Runnable action = selection;
                selection = null;
                if (action != null) action.run();
            }
        };
        popup.setContentView(panel);
        // Keep the blurred surface attached at its final alpha until the window is removed.
        popup.setEnterTransition(null);
        popup.setExitTransition(null);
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

    private AnimatorSet createAnimation(boolean showing) {
        if (animation != null) animation.cancel();
        float scale = showing ? 1f : SHOW_SCALE_FROM;
        AnimatorSet set = new AnimatorSet();
        set.playTogether(
                ObjectAnimator.ofFloat(panel, View.ALPHA, panel.getAlpha(), showing ? 1f : 0f),
                ObjectAnimator.ofFloat(panel, View.SCALE_X, panel.getScaleX(), scale),
                ObjectAnimator.ofFloat(panel, View.SCALE_Y, panel.getScaleY(), scale));
        set.setDuration(showing ? SHOW_DURATION : HIDE_DURATION);
        set.setInterpolator(showing ? SHOW_INTERPOLATOR : HIDE_INTERPOLATOR);
        return set;
    }

    public void show() {
        if (!anchor.isAttachedToWindow() || popup.isShowing()) return;
        View root = anchor.getRootView();
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) return;

        int width = Math.min(anchor.dp(196), root.getWidth());
        panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int height = panel.getMeasuredHeight();

        // PopupWindow uses the anchor's bottom-left corner relative to its root.
        int[] origin = new int[2];
        int[] location = new int[2];
        root.getLocationInWindow(origin);
        anchor.getLocationInWindow(location);
        int left = location[0] - origin[0];
        int top = location[1] - origin[1];
        int x = left + (anchor.getWidth() - width) / 2;
        if (x < 0) {
            x = left;
        } else if (x + width > root.getWidth()) {
            x = left + anchor.getWidth() - width;
        }
        x = Math.clamp(x, 0, root.getWidth() - width);

        int gap = anchor.dp(4);
        int below = root.getHeight() - top - anchor.getHeight() - gap;
        int above = top - gap;
        // If neither side fits, scroll on the roomier side without covering the anchor.
        boolean openAbove = height > below && above > below;
        height = Math.min(height, openAbove ? above : below);
        if (height <= 0) return;
        int yOffset = openAbove ? -anchor.getHeight() - gap - height : gap;

        popup.setWidth(width);
        popup.setHeight(height);
        closing = false;
        panel.setPivotX(Math.clamp(left + anchor.getWidth() / 2f - x, 0f, (float) width));
        panel.setPivotY(openAbove ? height : 0f);
        panel.setAlpha(0f);
        panel.setScaleX(SHOW_SCALE_FROM);
        panel.setScaleY(SHOW_SCALE_FROM);
        popup.showAsDropDown(anchor, x - left, yOffset, Gravity.LEFT);
        animation = createAnimation(true);
        animation.start();
    }
}
