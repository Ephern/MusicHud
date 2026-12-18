package indi.etern.musichud.client.ui.hud.renderer;

import indi.etern.musichud.client.ui.render.*;
import indi.etern.musichud.client.ui.render.gpu.legacy.LegacyGuiTextures;
import indi.etern.musichud.client.ui.render.pipeline.*;
import indi.etern.musichud.client.ui.render.text.*;

import indi.etern.musichud.client.ui.render.SceneStyle;
import indi.etern.musichud.client.utils.ui.Easing;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public class PlayerHeadRenderer implements RenderLayer {
    /** Logical skin layout size; HD textures scale every region by the same factor. */
    private static final int SKIN_LAYOUT_SIZE = 64;
    private static final float FACE_SCALE = 0.87f;
    private static final int TRANSITION_DURATION = 400;
    private static final float ALPHA_EPSILON = 0.003f;
    @Getter
    private SceneStyle hudStyle;
    @Getter
    private volatile Supplier<String> playerSkinSupplier;

    /**
     * Active cross-fade layers. Owned by the render thread only: {@link #setPlayerSkinSupplier}
     * just publishes the supplier so no transition state is ever mutated off the render thread.
     */
    private final List<SkinLayer> layers = new ArrayList<>();
    /**
     * The skin currently being faded in; {@code null} means the target is "no skin" (fade out).
     */
    @Nullable
    private String targetSkin;
    private long transitionStartTime = -1;

    private static final class SkinLayer {
        private final String skin;
        private float startAlpha;

        private SkinLayer(String skin, float startAlpha) {
            this.skin = skin;
            this.startAlpha = startAlpha;
        }
    }

    private record HeadLayout(float centerX, float centerY, float faceSide, float hatSide) {
    }

    public void setPlayerSkinSupplier(@Nullable Supplier<String> playerSkinSupplier) {
        this.playerSkinSupplier = playerSkinSupplier;
    }

    public boolean isVisible() {
        return !layers.isEmpty();
    }

    public void configure(SceneStyle hudStyle) {
        this.hudStyle = hudStyle;
    }

    @Override
    public void update() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;

        Supplier<String> supplier = playerSkinSupplier;
        if (supplier == null) {
            // Supplier removed (player quit / HUD idle): fade the head out.
            setTarget(null);
        } else {
            String skin = null;
            try {
                skin = supplier.get();
            } catch (Exception ignored) {
                // Render-thread supplier: a lookup failure must never break the HUD frame.
            }
            // A null sample is treated as "no skin" so a temporarily unavailable skin fades out.
            setTarget(skin);
        }

        if (progressAt(System.currentTimeMillis()) >= 1f) {
            // Transition settled: keep only the target layer, fully opaque, ready for the next one.
            layers.removeIf(layer -> !Objects.equals(layer.skin, targetSkin));
            for (SkinLayer layer : layers) {
                layer.startAlpha = 1f;
            }
        }
    }

    @Override
    public void render(SceneRenderContext context) {
        if (layers.isEmpty() || hudStyle == null) return;
        float width = hudStyle.getWidth();
        float height = hudStyle.getHeight();
        if (width <= 0f || height <= 0f) return;

        float progress = progressAt(System.currentTimeMillis());
        SceneStyle.AbsolutePosition absolutePosition = hudStyle.calcAbsolutePosition(context);
        float styleAlpha = hudStyle.calcAbsoluteAlpha();
        HeadLayout layout = snapHead(absolutePosition.x(), absolutePosition.y(), width, height);
        hudStyle.pushClip(context);
        try {
            for (SkinLayer layer : layers) {
                renderHead(context, layer.skin, layout, alphaAt(layer, progress) * styleAlpha);
            }
        } finally {
            hudStyle.popClip(context);
        }
    }

    /**
     * The inner face is snapped to a whole number of skin texels so its detail stays crisp. The
     * hat layer follows the 0.87 ratio and accepts fractional texel widths, so the head size may
     * deviate slightly from the layout box.
     */
    private void renderHead(SceneRenderContext context, String skinPath, HeadLayout layout, float alpha) {
        if (alpha <= ALPHA_EPSILON) {
            return;
        }
        SceneTextureRef texture = LegacyGuiTextures.resolve(
                skinPath, 8, 8, SKIN_LAYOUT_SIZE, SKIN_LAYOUT_SIZE,
                layout.faceSide(), layout.faceSide());
        if (texture == null) {
            return;
        }
        context.nextStratum();
        int tint = Mth.floor(Math.clamp(alpha, 0f, 1f) * 255f) << 24 | 0xFFFFFF;

        float faceLeft = layout.centerX() - layout.faceSide() * 0.5f;
        float faceTop = layout.centerY() - layout.faceSide() * 0.5f;
        float hatLeft = layout.centerX() - layout.hatSide() * 0.5f;
        float hatTop = layout.centerY() - layout.hatSide() * 0.5f;
        context.submitTexturedQuad(this, texture, context.currentPose(),
                faceLeft, faceTop, faceLeft + layout.faceSide(), faceTop + layout.faceSide(),
                8f / SKIN_LAYOUT_SIZE, 8f / SKIN_LAYOUT_SIZE,
                16f / SKIN_LAYOUT_SIZE, 16f / SKIN_LAYOUT_SIZE, tint);
        context.submitTexturedQuad(this, texture, context.currentPose(),
                hatLeft, hatTop, hatLeft + layout.hatSide(), hatTop + layout.hatSide(),
                40f / SKIN_LAYOUT_SIZE, 8f / SKIN_LAYOUT_SIZE,
                48f / SKIN_LAYOUT_SIZE, 16f / SKIN_LAYOUT_SIZE, tint);
    }

    private static HeadLayout snapHead(float x, float y, float width, float height) {
        float scale = guiScale();
        float side = Math.min(width, height);
        float centerX = x + width * 0.5f;
        float centerY = y + height * 0.5f;
        float faceSide = Math.max(8f, Math.round(side * FACE_SCALE * scale / 8f) * 8f) / scale;
        float hatSide = faceSide / FACE_SCALE;
        if (hatSide > side * 1.25f) {
            // A tiny layout box must not grow a whole texel step.
            hatSide = side;
            faceSide = side * FACE_SCALE;
        }
        return new HeadLayout(centerX, centerY, faceSide, hatSide);
    }

    private static float guiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null) {
            return 1f;
        }
        var window = minecraft.getWindow();
        //noinspection ConstantValue
        return window == null ? 1f : (float) Math.max(1.0, window.getGuiScale());
    }

    /**
     * Retargets the cross-fade while preserving the currently displayed composite. Every active
     * layer is frozen at its current alpha and then converges: the new target toward 1, the rest
     * toward 0. Because the frozen alphas always sum to 1 while a target exists, the layers keep
     * summing to 1 through any number of interruptions, so interrupting a transition never flashes.
     */
    private void setTarget(@Nullable String next) {
        if (Objects.equals(targetSkin, next)) return;
        long now = System.currentTimeMillis();
        float progress = progressAt(now);
        for (SkinLayer layer : layers) {
            layer.startAlpha = alphaAt(layer, progress);
        }
        layers.removeIf(layer -> layer.startAlpha < ALPHA_EPSILON);
        targetSkin = next;
        if (next != null && layers.stream().noneMatch(layer -> layer.skin.equals(next))) {
            // A layer that was already fading (e.g. A -> B -> A) keeps its frozen alpha.
            layers.add(new SkinLayer(next, 0f));
        }
        transitionStartTime = now;
    }

    private float progressAt(long now) {
        if (transitionStartTime < 0) return 1f;
        float linear = Math.clamp((float) (now - transitionStartTime) / TRANSITION_DURATION, 0f, 1f);
        return Easing.EASE_IN_OUT_SINE.getInterpolation(linear);
    }

    private float alphaAt(SkinLayer layer, float progress) {
        float goal = Objects.equals(layer.skin, targetSkin) ? 1f : 0f;
        return layer.startAlpha + (goal - layer.startAlpha) * progress;
    }
}
