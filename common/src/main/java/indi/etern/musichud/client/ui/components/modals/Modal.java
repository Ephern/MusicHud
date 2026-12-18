package indi.etern.musichud.client.ui.components.modals;

import icyllis.modernui.R;
import icyllis.modernui.animation.*;
import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ColorDrawable;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.mc.UIManager;
import icyllis.modernui.resources.TypedValue;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.Easing;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

import java.util.function.BiConsumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

@SuppressWarnings("UnstableApiUsage")
public class Modal {
    private static final int MAX_WIDTH = 400;
    private static final int CORNER_RADIUS = 12;
    private static final int CONTENT_PADDING = 24;
    private static final int BUTTON_PADDING = 16;
    private static final int BUTTON_GAP = 8;
    private static final int DIVIDER_HEIGHT = 1;
    private static final int SCREEN_DIM_COLOR = 0xA0000000;
    private static final int SHOW_DURATION = 200;
    private static final int DISMISS_DURATION = 150;

    /** Space reserved for the modal title, divider and button row. */
    private static final int RESERVED_HEIGHT_DP = 180;
    private static final int FALLBACK_HEIGHT_DP = 200;

    @Getter
    private final PopupWindow popupWindow;

    private final View dimView;
    private final LinearLayout card;

    private AnimatorSet currentAnimation;
    private boolean isDismissing;
    private boolean finishingAnimation;

    public static Modal titled(Context context, String title, View content, ActionButton... buttons) {
        TextView heading = new TextView(context);
        heading.setText(title);
        return new Modal(context, heading, content, buttons);
    }

    public static TextView text(Context context, CharSequence value, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(Theme.TEXT_SIZE_NORMAL);
        view.setTextColor(color);
        return view;
    }

    public static ScrollView scrollable(View content) {
        ScrollView scroll = new MaxHeightScrollView(content.getContext());
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return scroll;
    }

    private static final class MaxHeightScrollView extends ScrollView {
        MaxHeightScrollView(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int available = MeasureSpec.getSize(heightMeasureSpec);
            int cap = available > 0
                    ? Math.max(dp(80), available - dp(RESERVED_HEIGHT_DP))
                    : dp(FALLBACK_HEIGHT_DP);
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
        }
    }

    public Modal(Context context, View contentView, ActionButton... buttons) {
        this(context, null, contentView, buttons);
    }

    public Modal(Context context, TextView titleView, View contentView, ActionButton... buttons) {
        popupWindow = new PopupWindow(context) {
            @Override
            public void dismiss() {
                if (!isDismissing && popupWindow.isShowing() && !finishingAnimation) {
                    Modal.this.dismiss();
                } else {
                    super.dismiss();
                }
            }
        };

        dimView = new View(context);
        dimView.setBackground(new ColorDrawable(SCREEN_DIM_COLOR));
        dimView.setClickable(true);
        dimView.setOnClickListener(v -> dismiss());

        card = new LinearLayout(context) {
            {
                setOrientation(LinearLayout.VERTICAL);
            }

            @Override
            public boolean onTouchEvent(@NonNull MotionEvent event) {
                super.onTouchEvent(event);
                return true;
            }
        };
        PanelStyle.applyDynamically(card, card.dp(CORNER_RADIUS), null,
                InsetBackgroundFactory.BackdropBlur.NONE);

        int topPadding = card.dp(CONTENT_PADDING);
        int sidePadding = card.dp(CONTENT_PADDING);
        int bottomPadding = card.dp(CONTENT_PADDING);
        card.setPadding(sidePadding, topPadding, sidePadding, bottomPadding);

        if (titleView != null) {
            TypedValue tv = new TypedValue();
            var theme = context.getTheme();
            if (theme.resolveAttribute(R.ns, R.attr.colorOnSurface, tv, true)) {
                titleView.setTextColor(theme.getResources().loadColorStateList(tv, null, theme));
            } else {
                titleView.setTextColor(0xFFFFFFFF);
            }
            titleView.setTextSize(Theme.TEXT_SIZE_LARGER);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            titleParams.setMargins(0, 0, 0, card.dp(CONTENT_PADDING));
            card.addView(titleView, titleParams);
        }

        contentView.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card.addView(contentView);

        View divider = new View(context);
        ShapeDrawable dividerBg = new ShapeDrawable();
        dividerBg.setShape(ShapeDrawable.HLINE);
        dividerBg.setSize(card.dp(DIVIDER_HEIGHT), card.dp(DIVIDER_HEIGHT));
        dividerBg.setColor(Theme.DIVIDER_COLOR);
        divider.setBackground(dividerBg);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                MATCH_PARENT, card.dp(DIVIDER_HEIGHT));
        dividerParams.setMargins(0, card.dp(CONTENT_PADDING), 0, card.dp(BUTTON_PADDING));
        card.addView(divider, dividerParams);

        LinearLayout buttonRow = new LinearLayout(context);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonRow.setGravity(Gravity.CENTER);
        card.addView(buttonRow, new LinearLayout.LayoutParams(
                MATCH_PARENT, card.dp(32)));

        float weight = 1.0f;
        int gapPx = card.dp(BUTTON_GAP);

        InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder().cornerRadius(card.dp(8)).build();

        for (int i = 0; i < buttons.length; i++) {
            ActionButton buttonMeta = buttons[i];
            Button button = new Button(context);
            button.setText(buttonMeta.getText());
            TypedValue btnTv = new TypedValue();
            if (context.getTheme().resolveAttribute(R.ns, R.attr.colorOnSurface, btnTv, true)) {
                button.setTextColor(context.getTheme().getResources().loadColorStateList(btnTv, null, context.getTheme()));
            } else {
                button.setTextColor(0xFFFFFFFF);
            }
            button.setGravity(Gravity.CENTER);
            button.setTextSize(14);
            button.setOnClickListener(v -> buttonMeta.getOnClickListener().accept(buttonMeta, this));

            backgroundFactory.applyBackgroundTo(button);

            LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                    0, MATCH_PARENT, weight);
            if (i < buttons.length - 1) {
                btnParams.setMargins(0, 0, gapPx, 0);
            }
            buttonRow.addView(button, btnParams);

            buttonMeta.injectView(button, buttonRow);
        }

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                card.dp(MAX_WIDTH), WRAP_CONTENT);
        cardParams.gravity = Gravity.CENTER;

        ModalOverlay overlayFrame = new ModalOverlay(context, dimView, card, SCREEN_DIM_COLOR,
                card.dp(CORNER_RADIUS), card.dp(PanelStyle.BACK_DROP_BLUR_RADIUS));
        overlayFrame.addView(dimView, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        overlayFrame.addView(card, cardParams);

        popupWindow.setContentView(overlayFrame);
        popupWindow.setWidth(MATCH_PARENT);
        popupWindow.setHeight(MATCH_PARENT);
        popupWindow.setFocusable(true);
        popupWindow.setOutsideTouchable(false);
        popupWindow.setTouchModal(true);
    }

    public void show() {
        //noinspection UnstableApiUsage
        View decorView = UIManager.getInstance().getDecorView();
        if (decorView == null) {
            return;
        }
        long now = System.currentTimeMillis();
        decorView.dispatchGenericMotionEvent(
                MotionEvent.obtain(now, MotionEvent.ACTION_HOVER_EXIT, 0, 0, 0)
        );

        View focused = decorView.findFocus();
        if (focused != null) {
            focused.clearFocus();
        }

        card.setAlpha(0f);
        card.setScaleX(0.95f);
        card.setScaleY(0.95f);
        dimView.setAlpha(0f);
        dimView.setClickable(true);

        isDismissing = false;
        finishingAnimation = false;

        popupWindow.showAtLocation(decorView, Gravity.CENTER, 0, 0);
        popupWindow.getContentView().setFocusableInTouchMode(true);
        popupWindow.getContentView().requestFocus();

        card.post(() -> {
            card.setPivotX(card.getWidth() / 2f);
            card.setPivotY(card.getHeight() / 2f);

            ObjectAnimator dimFadeIn = ObjectAnimator.ofFloat(dimView, View.ALPHA, 0f, 1f);
            ObjectAnimator cardFadeIn = ObjectAnimator.ofFloat(card, View.ALPHA, 0f, 1f);
            ObjectAnimator cardScaleXIn = ObjectAnimator.ofFloat(card, View.SCALE_X, 0.95f, 1f);
            ObjectAnimator cardScaleYIn = ObjectAnimator.ofFloat(card, View.SCALE_Y, 0.95f, 1f);

            currentAnimation = new AnimatorSet();
            currentAnimation.playTogether(dimFadeIn, cardFadeIn, cardScaleXIn, cardScaleYIn);
            currentAnimation.setDuration(SHOW_DURATION);
            currentAnimation.setInterpolator(Easing.EASE_OUT_QUAD);
            currentAnimation.start();
            currentAnimation.addListener(new AnimatorListener() {
                @Override
                public void onAnimationEnd(@NotNull Animator animation) {
                    LayoutTransition layoutTransition = new LayoutTransition();
                    layoutTransition.enableTransitionType(LayoutTransition.CHANGING);
                    card.setLayoutTransition(layoutTransition);
                }
            });
        });
    }

    public void dismiss() {
        if (isDismissing || !popupWindow.isShowing()) {
            return;
        }
        isDismissing = true;

        dimView.setClickable(false);

        if (currentAnimation != null) {
            currentAnimation.cancel();
        }

        ObjectAnimator dimFadeOut = ObjectAnimator.ofFloat(dimView, View.ALPHA, dimView.getAlpha(), 0f);
        ObjectAnimator cardFadeOut = ObjectAnimator.ofFloat(card, View.ALPHA,
                card.getAlpha(), 0f);
        ObjectAnimator cardScaleXOut = ObjectAnimator.ofFloat(card, View.SCALE_X,
                card.getScaleX(), 0.95f);
        ObjectAnimator cardScaleYOut = ObjectAnimator.ofFloat(card, View.SCALE_Y,
                card.getScaleY(), 0.95f);

        AnimatorSet set = new AnimatorSet();
        set.playTogether(dimFadeOut, cardFadeOut, cardScaleXOut, cardScaleYOut);
        set.setDuration(DISMISS_DURATION);
        set.setInterpolator(Easing.EASE_IN_QUAD);
        set.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                finishingAnimation = true;
                popupWindow.dismiss();
                finishingAnimation = false;
                isDismissing = false;
            }
        });
        set.start();
    }

    public void setOnDismissListener(PopupWindow.OnDismissListener listener) {
        popupWindow.setOnDismissListener(listener);
    }

    public boolean isShowing() {
        return popupWindow.isShowing();
    }

    public static final class ActionButton {
        @Getter
        private final BiConsumer<ActionButton, Modal> onClickListener;
        @Getter
        private String text;
        @Getter
        private Button button;
        private ViewGroup parent;

        public ActionButton(String text, BiConsumer<ActionButton, Modal> onClickListener) {
            this.text = text;
            this.onClickListener = onClickListener;
        }

        void injectView(Button button, ViewGroup parent) {
            this.button = button;
            this.parent = parent;
        }

        public void setText(String text) {
            this.text = text;
            if (button != null) {
                button.setText(text);
            }
        }

        public void setEnabled(boolean enabled) {
            if (button != null) {
                button.setEnabled(enabled);
            }
        }

        public void animateVisibility(boolean show, int duration) {
            if (button == null || parent == null) return;

            if (show) {
                if (button.getVisibility() != View.GONE) return;
                button.setVisibility(View.VISIBLE);
                button.setAlpha(0f);
                button.setScaleX(0f);
            }

            float targetAlpha = show ? 1f : 0f;
            float targetScaleX = show ? 1f : 0f;

            ObjectAnimator alpha = ObjectAnimator.ofFloat(button, View.ALPHA, button.getAlpha(), targetAlpha);
            ObjectAnimator scaleX = ObjectAnimator.ofFloat(button, View.SCALE_X, button.getScaleX(), targetScaleX);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(alpha, scaleX);
            set.setDuration(duration);
            set.setInterpolator(show ? Easing.EASE_OUT_QUAD : Easing.EASE_IN_QUAD);
            if (!show) {
                set.addListener(new AnimatorListener() {
                    @Override
                    public void onAnimationEnd(@NonNull Animator animation) {
                        button.setVisibility(View.GONE);
                        button.setScaleX(1f);
                        button.setAlpha(1f);
                    }
                });
            }
            set.start();
        }
    }
}
