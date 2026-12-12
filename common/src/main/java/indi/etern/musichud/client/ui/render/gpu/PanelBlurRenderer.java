package indi.etern.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.Rect2i;
import indi.etern.musichud.MusicHud;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Blurs the main render target under every HUD config panel.
 * <p>
 * All panels share one capture: their union (the full window in the layout editor) is blurred once, and each panel samples
 * its own sub-rect through {@link HudPanelBackdrop#covered()}. The panel regions are published
 * here, before the UI recording that samples them is submitted, so the content shown this frame is
 * current. A replaced result is retired rather than released: a recording made before the
 * replacement may still sample it.
 */
public final class PanelBlurRenderer {
    private static final Logger LOGGER = MusicHud.getLogger(PanelBlurRenderer.class);
    private static final int RETIRE_FRAMES = 2;
    private static final int QUANTIZE = 64;

    private Pipeline pipeline;
    private final List<Retired> retired = new ArrayList<>();
    private long frame;

    public void render(SceneGpuContext gpu, SceneGpuContext.MainColorSource source, boolean editor) {
        HudPanelBackdrop.Region region = HudPanelBackdrop.union();
        if (!editor || source == null || gpu == null) {
            HudPanelBackdrop.discardScene();
        }
        if (gpu == null || source == null || (!editor && region == null)) {
            return;
        }
        frame++;
        purgeRetired();
        try {
            float sigma = region == null ? 0f : region.sigma();
            if (editor) {
                // UI-layer popups can extend beyond every panel. Reuse this capture for both
                // the sharp pixels under transparent UI and the panel blur pyramid.
                region = new HudPanelBackdrop.Region(0, 0, source.width(), source.height(), 0f, sigma);
            }
            int padding = (int) Math.ceil(sigma * 3f) + 2;
            int needWidth = Math.min(source.width(), region.left() + region.width() + padding)
                    - Math.max(0, region.left() - padding);
            int needHeight = Math.min(source.height(), region.top() + region.height() + padding)
                    - Math.max(0, region.top() - padding);
            if (needWidth < 1 || needHeight < 1) {
                return;
            }
            // Grow-only and quantized: a sliding panel changes the union every frame, but the
            // capture/blur targets should not be rebuilt that often.
            int minWidth = pipeline == null ? 0 : Math.min(pipeline.width, source.width());
            int minHeight = pipeline == null ? 0 : Math.min(pipeline.height, source.height());
            int width = Math.clamp(quantize(needWidth), minWidth, source.width());
            int height = Math.clamp(quantize(needHeight), minHeight, source.height());
            Pipeline current = usePipeline(gpu, width, height, sigma);
            int left = Math.clamp(region.left() - padding, 0, Math.max(0, source.width() - width));
            int top = Math.clamp(region.top() - padding, 0, Math.max(0, source.height() - height));
            SceneGpuTexture captured = current.capture.capture(gpu, source,
                    new SceneCapture.Region(left, top, width, height), 1);
            if (captured == null) {
                HudPanelBackdrop.discardScene();
                return;
            }
            if (editor) HudPanelBackdrop.publishScene(captured);
            if (sigma <= 0f) return;
            SceneBlur.PendingBlur pending = current.blur.prepare(gpu,
                    captured.width(), captured.height(), sigma);
            if (pending == null || !pending.apply(gpu, captured)) {
                return;
            }
            HudPanelBackdrop.publish(pending.target(),
                    new Rect2i(left, top, left + width, top + height));
        } catch (RuntimeException failure) {
            HudPanelBackdrop.discardScene();
            LOGGER.debug("While blurring the HUD config panel backdrop", failure);
        }
    }

    private static int quantize(int size) {
        return Math.max(QUANTIZE, ((size + QUANTIZE - 1) / QUANTIZE) * QUANTIZE);
    }

    private Pipeline usePipeline(SceneGpuContext gpu, int width, int height, float sigma) {
        // SceneBlur keeps its result across level changes, so only a size change needs a new
        // pipeline.
        Pipeline current = pipeline;
        if (current != null && current.owner == gpu && current.width == width && current.height == height) {
            current.level = SceneBlur.levelFor(width, height, sigma);
            return current;
        }
        if (current != null) {
            HudPanelBackdrop.discardScene();
            retired.add(new Retired(frame, current));
        }
        pipeline = new Pipeline(gpu, width, height, SceneBlur.levelFor(width, height, sigma));
        return pipeline;
    }

    private void purgeRetired() {
        for (Iterator<Retired> iterator = retired.iterator(); iterator.hasNext(); ) {
            Retired entry = iterator.next();
            if (frame - entry.frame >= RETIRE_FRAMES) {
                entry.pipeline.release();
                iterator.remove();
            }
        }
    }

    public void release() {
        if (pipeline != null) {
            SceneRetirement.retire(pipeline::release);
            pipeline = null;
        }
        for (Retired entry : retired) {
            SceneRetirement.retire(entry.pipeline::release);
        }
        retired.clear();
    }

    private static final class Pipeline {
        final SceneGpuContext owner;
        final int width;
        final int height;
        int level;
        final SceneCapture capture = new SceneCapture();
        final SceneBlur blur = new SceneBlur(SceneTextureFormat.RGBA8);

        Pipeline(SceneGpuContext owner, int width, int height, int level) {
            this.owner = owner;
            this.width = width;
            this.height = height;
            this.level = level;
        }

        void release() {
            capture.release();
            blur.release();
        }
    }

    private record Retired(long frame, Pipeline pipeline) {
    }
}
