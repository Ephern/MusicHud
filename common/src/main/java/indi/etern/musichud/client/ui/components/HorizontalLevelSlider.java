package indi.etern.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Canvas;
import icyllis.modernui.graphics.LinearGradient;
import icyllis.modernui.graphics.Paint;
import icyllis.modernui.graphics.Shader;
import icyllis.modernui.widget.SeekBar;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.utils.ui.SpringValue;
import org.jetbrains.annotations.NotNull;

/** The volume slider's pill fill with native SeekBar input, stepping and accessibility. */
public final class HorizontalLevelSlider extends SeekBar {
    private final Paint track = new Paint();
    private final Paint fill = new Paint();
    private final SpringValue level = new SpringValue(0.1f, 1f);
    private boolean initialized;

    public HorizontalLevelSlider(Context context) {
        super(context);
        setBackground(null);
        setThumb(null);
        setThumbOffset(0);
        setPadding(dp(2), 0, dp(2), 0);
        track.setAntiAlias(true);
        track.setColor(0x30FFFFFF);
        fill.setAntiAlias(true);
        fill.setShader(new LinearGradient(0, 0, -dp(24), 0,
                new int[]{Theme.PROGRESS_HEAD_COLOR, Theme.PROGRESS_TAIL_COLOR},
                null, Shader.TileMode.CLAMP, null));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(dp(80), widthSpec), resolveSize(dp(30), heightSpec));
    }

    @Override
    protected void onDraw(@NotNull Canvas canvas) {
        float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
        if (right <= left) return;
        float target = (getProgress() - getMin()) / (float) Math.max(1, getMax() - getMin());
        long now = System.nanoTime();
        if (!initialized) {
            level.jumpTo(target);
            initialized = true;
        }
        // Advance the previous segment first, even when the pointer moves every frame.
        level.update(now);
        if (target != level.getTarget()) level.setTarget(target, now);
        if (level.isSettled(.0005f, .005f)) level.jumpTo(target);
        else postInvalidateOnAnimation();

        float radius = dp(4) / 2f, y = getHeight() / 2f;
        canvas.drawRoundRect(left, y - radius, right, y + radius, radius, track);
        float fraction = Math.clamp(level.getValue(), 0f, 1f);
        float length = (right - left) * fraction;
        if (length <= 0) return;
        fill.setAlphaF(Math.min(1, fraction / .01f));
        int save = canvas.save();
        canvas.translate(left + length, y);
        canvas.drawRoundRect(-length, -radius, 0, radius, Math.min(radius, length / 2), fill);
        canvas.restoreToCount(save);
    }
}
