package indi.etern.musichud.client.ui.hud.renderer;

import indi.etern.musichud.client.ui.render.*;
import indi.etern.musichud.client.ui.render.text.*;

import icyllis.modernui.mc.text.ModernStringSplitter;
import icyllis.modernui.mc.text.TextLayoutEngine;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.SceneStyle;
import indi.etern.musichud.client.ui.render.text.GradientSpec;
import indi.etern.musichud.client.utils.ui.Easing;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Getter
@Setter
public class TextRenderer implements RenderLayer {
    /** Left edge mask fade-in window before the marquee starts moving. */
    private static final float MARQUEE_FADE_IN_MS = 200f;
    private int vanillaLineHeight = -1;
    private ModernStringSplitter modernStringSplitter = null;
    private TextStyle currentTextData;
    private SceneStyle hudStyle;
    private int baseColor;
    private Position position;
    /** Per-text-element overflow scrolling; other text can stay static/trimmed. */
    private boolean marqueeEnabled = true;
    /** Explicit font size; {@code <= 0} derives it from the style height. */
    private float fontSize = -1;
    private int marqueeIntervalMillis = 5000;
    private Easing marqueeStartAndEndUpSpeedEasing = Easing.EASE_IN_OUT_SINE;
    private float marqueeSpaceWeight = 0.4f;
    /** Edge mask width, in units of the text height. */
    private float marqueeEdgeFadeWidth = 0.9f;
    private TextStyle nextTextData;
    private float transitionProgress = 1.0f;
    private boolean isTransitioning = false;
    private float transitionSpeed = 4.0f;
    private long lastUpdateTime = System.currentTimeMillis();
    private float marqueeDuration = 10000;
    private String measuredCurrentText;
    private String measuredNextText;
    private float measuredHeight = -1;
    private float measuredDisplayWidth;
    /**
     * Optional horizontal gradient; when set the text is drawn with per-vertex gradient colors
     * instead of a single color. {@code null} keeps the legacy flat path.
     */
    private GradientSpec gradient;
    /** Ellipsis-trimmed text is stable per (text, available width); it is rebuilt every frame. */
    private final Map<String, String> trimmedCache = new HashMap<>();
    private float trimmedCacheMaxWidth = Float.NaN;

    public TextRenderer() {
        try {
            modernStringSplitter = TextLayoutEngine.getInstance().getStringSplitter();
        } catch (Throwable t) {
            MusicHud.getLogger(TextRenderer.class).debug("ModernTextEngine is disabled", t);
        }
    }

    public void configure(SceneStyle hudStyle, int baseColor, Position position) {
        configure(hudStyle, baseColor, position, -1);
    }

    public void configure(SceneStyle hudStyle, int baseColor, Position position, float fontSize) {
        configure(hudStyle, baseColor, position, fontSize, true);
    }

    public void configure(SceneStyle hudStyle, int baseColor, Position position, float fontSize,
                          boolean marquee) {
        this.hudStyle = hudStyle;
        if (this.baseColor != baseColor) {
            this.baseColor = baseColor;
            // The current/next runs keep their own color; a style edit must apply without new text.
            if (currentTextData != null) {
                currentTextData.baseColor = baseColor;
            }
            if (nextTextData != null) {
                nextTextData.baseColor = baseColor;
            }
        }
        this.position = position;
        this.fontSize = fontSize;
        this.marqueeEnabled = marquee;
    }

    private float effectiveFontSize() {
        return fontSize > 0 ? fontSize : hudStyle.getHeight();
    }

    public void setText(String text) {
        if (text == null) {
            text = "";
        }

        if (currentTextData == null) {
            currentTextData = new TextStyle(text, baseColor);
            transitionProgress = 1.0f;
            isTransitioning = false;
            nextTextData = null;
        } else if (text.equals(currentTextData.text)) {
            if (isTransitioning) {
                currentTextData.text = text;
                transitionProgress = 1.0f;
                isTransitioning = false;
                nextTextData = null;
            }
        } else {
            if (isTransitioning) {
                // Retarget mid-transition: keep the incoming text when it matches, otherwise
                // snap to it and start over.
                if (nextTextData == null || !text.equals(nextTextData.text)) {
                    if (nextTextData != null) {
                        currentTextData = nextTextData;
                    }
                    nextTextData = new TextStyle(text, baseColor);
                    transitionProgress = 0.0f;
                    lastUpdateTime = System.currentTimeMillis();
                }
            } else {
                nextTextData = new TextStyle(text, baseColor);
                transitionProgress = 0.0f;
                isTransitioning = true;
                lastUpdateTime = System.currentTimeMillis();
            }
        }
    }

    private void updateTransition() {
        if (!isTransitioning) return;

        long currentTime = System.currentTimeMillis();
        float deltaTime = (currentTime - lastUpdateTime) / 1000.0f;
        lastUpdateTime = currentTime;

        transitionProgress += deltaTime * transitionSpeed;

        if (transitionProgress >= 1.0f) {
            transitionProgress = 1.0f;
            if (nextTextData != null) {
                currentTextData = nextTextData;
            }
            nextTextData = null;
            isTransitioning = false;
        }
    }

    @Override
    public void update() {
        updateTransition();
    }

    public void render(SceneRenderContext context) {
        if (hudStyle == null || currentTextData == null
                || hudStyle.getHeight() <= 0 || hudStyle.getWidth() <= 0) {
            return;
        }

        if (vanillaLineHeight < 0) {
            vanillaLineHeight = Minecraft.getInstance().font.lineHeight;
        }

        float scale = effectiveFontSize() / vanillaLineHeight;

        SceneStyle.AbsolutePosition absolutePosition = hudStyle.calcAbsolutePosition(context);

        hudStyle.pushClip(context);
        try {
            if (!isTransitioning || nextTextData == null) {
                renderText(context, currentTextData, absolutePosition, scale, 1.0f);
            } else {
                float oldAlpha = 1.0f - transitionProgress;
                if (oldAlpha > 0) {
                    renderText(context, currentTextData, absolutePosition, scale, oldAlpha);
                }

                float newAlpha = transitionProgress;
                if (newAlpha > 0) {
                    renderText(context, nextTextData, absolutePosition, scale, newAlpha);
                }
            }
        } finally {
            hudStyle.popClip(context);
        }
    }

    private void renderText(SceneRenderContext context, TextStyle textData, SceneStyle.AbsolutePosition absolutePosition,
                            float scale, float alpha) {
        String text = textData.text;
        if (text == null || text.isEmpty()) return;

        float absoluteAlpha = alpha * hudStyle.calcAbsoluteAlpha();
        int color = getColorWithAlpha(textData.baseColor, absoluteAlpha);

        float font = scale * vanillaLineHeight;
        float boxLeft = absolutePosition.x();
        float boxWidth = hudStyle.getWidth();
        float boxHeight = hudStyle.getHeight();
        float boxRight = boxLeft + boxWidth;
        float y = absolutePosition.y() + Math.max(0f, (boxHeight - font) / 2f);

        float textRenderWidth = scale * measureWidth(text);
        boolean overflow = textRenderWidth > boxWidth + 0.5f;
        boolean marquee = overflow && marqueeEnabled;
        if (overflow && !marquee) {
            text = trimToWidth(text, boxWidth / scale);
            if (text.isEmpty()) return;
            textRenderWidth = scale * measureWidth(text);
            overflow = false;
        }

        float x = switch (position) {
            case LEFT -> boxLeft;
            case CENTER -> boxLeft + (boxWidth - textRenderWidth) / 2f;
            case RIGHT -> boxRight - textRenderWidth;
        };
        float marqueeWidth = 0;
        float marqueeOffset = 0;
        float fadeBandLeft = 0;
        float fadeBandRight = 0;
        float fadeStrengthLeft = 0;
        float fadeStrengthRight = 0;
        if (marquee) {
            marqueeWidth = textRenderWidth + boxWidth * marqueeSpaceWeight;
            // keep the phase in long arithmetic: as a float, the elapsed milliseconds lose
            // precision once the HUD has been running for a while (16 ms steps past 2^24)
            long cycleMs = (long) (marqueeDuration + marqueeIntervalMillis);
            float marqueePhase = cycleMs > 0
                    ? (float) ((System.currentTimeMillis() - lastUpdateTime) % cycleMs) : 0f;
            float marqueeElapsedTime = Math.max(0f, marqueePhase - marqueeIntervalMillis);
            float marqueeProgress = marqueeDuration > 0
                    ? marqueeStartAndEndUpSpeedEasing.getInterpolation(marqueeElapsedTime / marqueeDuration)
                    : 0f;
            marqueeOffset = marqueeProgress * marqueeWidth;
            x = boxLeft - marqueeOffset;
            float baseBand = Math.min(font * marqueeEdgeFadeWidth, boxWidth * 0.4f);
            // the right edge always cuts the run, so it always dissolves; clamping the band to
            // the overhang keeps text that is still fully visible from being dimmed
            fadeBandRight = Math.min(baseBand, textRenderWidth - boxWidth);
            fadeStrengthRight = 1f;
            // the left edge only cuts the leading run, i.e. exactly while it still crosses the
            // box: fade in during the last MARQUEE_FADE_IN_MS of the pause, then drop the mask
            // the instant the run has fully left. At that moment the band holds no text, so
            // the mask vanishing is invisible, and it stays gone while the pause brings the
            // wrapped copy back to its initial position.
            fadeBandLeft = baseBand;
            if (marqueeOffset <= textRenderWidth + 0.5f) {
                float fadeInStart = Math.max(0f, marqueeIntervalMillis - MARQUEE_FADE_IN_MS);
                fadeStrengthLeft = TextEdgeFade.smoothstep(
                        (marqueePhase - fadeInStart) / MARQUEE_FADE_IN_MS);
            }
        }
        // One pixel of slack only: right-aligned runs must not be clipped by rounding, but the
        // scissor must never grow into the neighbouring element.
        float drawnRight = Math.min(boxRight + 1f, Math.max(boxLeft, x) + textRenderWidth + 1f);
        context.pushScissor((int) boxLeft, (int) y, (int) Math.ceil(drawnRight),
                (int) (y + boxHeight + 1));
        Transforming transform = context.transform();
        String finalText = text;
        TextEdgeFade fade = TextEdgeFade.between(boxLeft, boxRight, fadeBandLeft, fadeBandRight,
                fadeStrengthLeft, fadeStrengthRight, x, scale);
        transform.translate(x, y)
                .subTransform(transforming -> {
                    transforming.scale(scale)
                            .then(transforming1 -> {
                                drawTextRun(context, finalText, color, absoluteAlpha, fade);
                            });
                });
        if (marquee) {
            if (marqueeWidth - marqueeOffset < boxWidth) {
                TextEdgeFade wrapFade = TextEdgeFade.between(boxLeft, boxRight, fadeBandLeft, fadeBandRight,
                        fadeStrengthLeft, fadeStrengthRight, x + marqueeWidth, scale);
                transform.translate(marqueeWidth, 0)
                        .subTransform(transforming -> {
                            transforming.scale(scale)
                                    .then(transforming1 -> {
                                        drawTextRun(context, finalText, color, absoluteAlpha, wrapFade);
                                    });
                        });
            }
        }
        transform.end();
        context.popScissor();
    }

    private void drawTextRun(SceneRenderContext context, String text, int color, float alpha, TextEdgeFade fade) {
        Font font = Minecraft.getInstance().font;
        if (gradient != null) {
            context.drawGradientString(font, text, 0, 0, gradient, alpha, fade);
        } else {
            // color already carries the transition alpha, so the per-glyph alpha stays neutral
            context.drawGradientString(font, text, 0, 0, GradientSpec.flat(color), 1f, fade);
        }
    }

    private int getColorWithAlpha(int baseColor, float alpha) {
        float a = ((baseColor >> 24) & 0xff) / 255.0f;
        int alphaValue = (int) (a * alpha * 255);
        alphaValue = Math.clamp(alphaValue, 0, 255);
        return (alphaValue << 24) | (baseColor & 0x00FFFFFF);
    }

    public float measureDisplayWidth(float height) {
        String current = currentTextData == null ? null : currentTextData.text;
        String next = isTransitioning && nextTextData != null ? nextTextData.text : null;
        if ((current == null || current.isEmpty()) && (next == null || next.isEmpty())) {
            return 0f;
        }
        if (Objects.equals(current, measuredCurrentText)
                && Objects.equals(next, measuredNextText)
                && height == measuredHeight) {
            return measuredDisplayWidth;
        }
        if (vanillaLineHeight < 0) {
            vanillaLineHeight = Minecraft.getInstance().font.lineHeight;
        }
        float width = 0;
        if (current != null && !current.isEmpty()) {
            width = measureWidth(current);
        }
        if (next != null && !next.isEmpty()) {
            width = Math.max(width, measureWidth(next));
        }
        measuredCurrentText = current;
        measuredNextText = next;
        measuredHeight = height;
        measuredDisplayWidth = width * (height / vanillaLineHeight);
        return measuredDisplayWidth;
    }

    private String trimToWidth(String text, float maxWidth) {
        if (maxWidth != trimmedCacheMaxWidth) {
            trimmedCache.clear();
            trimmedCacheMaxWidth = maxWidth;
        }
        String cached = trimmedCache.get(text);
        if (cached != null) {
            return cached;
        }
        String trimmed = computeTrimmedText(text, maxWidth);
        if (trimmedCache.size() >= 8) {
            trimmedCache.clear();
        }
        trimmedCache.put(text, trimmed);
        return trimmed;
    }

    private String computeTrimmedText(String text, float maxWidth) {
        if (modernStringSplitter != null) {
            int maxIndex = modernStringSplitter.indexByWidth(text, maxWidth, Style.EMPTY);
            String trimmed = text.substring(0, maxIndex);
            if (maxIndex < text.length()) {
                trimmed = addEllipsis(trimmed);
            }
            return trimmed;
        }

        return trimWithVanilla(text, maxWidth);
    }

    private String trimWithVanilla(String text, float maxWidth) {
        float width = 0;
        int index = 0;
        final int len = text.length();
        while (index < len) {
            int codePoint = text.codePointAt(index);
            int cpLen = Character.charCount(codePoint);
            String cpStr = new String(new int[]{codePoint}, 0, 1);
            int w = Minecraft.getInstance().font.width(cpStr);
            if (width + w > maxWidth) {
                break;
            }
            width += w;
            index += cpLen;
        }

        String trimmed = text.substring(0, index);
        if (index < len) {
            trimmed = addEllipsis(trimmed);
        }
        return trimmed;
    }

    private String addEllipsis(String base) {
        if (base.length() <= 3) {
            return "";
        }
        int cut = Math.max(0, base.length() - 3);
        return base.substring(0, cut) + "...";
    }

    private float measureWidth(String text) {
        return rawWidth(text);
    }

    /** Rendered width of {@code text} at {@code fontSizePx}; used by the layout measure pass. */
    public static float measureTextWidth(String text, float fontSizePx) {
        if (text == null || text.isEmpty() || fontSizePx <= 0) {
            return 0f;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // HudScene is built while Minecraft is still starting, before the font exists.
        if (minecraft == null || minecraft.font == null) {
            return 0f;
        }
        int lineHeight = minecraft.font.lineHeight;
        if (lineHeight <= 0) {
            return 0f;
        }
        return rawWidth(text) * (fontSizePx / lineHeight);
    }

    private static float rawWidth(String text) {
        try {
            ModernStringSplitter splitter = TextLayoutEngine.getInstance().getStringSplitter();
            if (splitter != null) {
                return splitter.measureText(text);
            }
        } catch (Throwable ignored) {
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null || minecraft.font == null ? 0f : minecraft.font.width(text);
    }

    public enum Position {
        LEFT,
        CENTER,
        RIGHT
    }

    public static class TextStyle {
        public int baseColor;
        public String text;

        public TextStyle(String text, int baseColor) {
            this.text = text;
            this.baseColor = baseColor;
        }
    }
}