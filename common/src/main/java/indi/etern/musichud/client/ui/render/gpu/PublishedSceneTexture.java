package indi.etern.musichud.client.ui.render.gpu;

import icyllis.arc3d.sketch.Image;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.interop.InteropTarget;
import indi.etern.musichud.client.ui.render.interop.InteropUsage;
import indi.etern.musichud.client.ui.render.interop.SceneInterop;
import org.jetbrains.annotations.Nullable;

/**
 * A scene texture written on the render thread and sampled on the UI thread. The wrapper is
 * non-owning, so the producer must keep the texture alive while an image is referenced; consumers
 * drop the wrapper when the producer publishes a different texture.
 */
public final class PublishedSceneTexture {
    private static final java.util.concurrent.atomic.AtomicBoolean EXPORT_FAILURE_LOGGED =
            new java.util.concurrent.atomic.AtomicBoolean();
    private volatile SceneGpuTexture texture;
    private SceneGpuTexture wrappedSource;
    private InteropTarget target;
    private int consumers;

    public void publish(@Nullable SceneGpuTexture texture) {
        this.texture = texture;
    }

    public @Nullable SceneGpuTexture texture() {
        return texture;
    }

    public synchronized void registerConsumer() {
        consumers++;
    }

    public synchronized void unregisterConsumer() {
        if (consumers > 0) {
            consumers--;
        }
        if (consumers == 0) {
            release();
        }
    }

    public synchronized @Nullable Image image() {
        SceneGpuTexture current = texture;
        if (current == null || current.isClosed()) {
            return null;
        }
        if (target != null && wrappedSource == current) {
            return target.arcImage();
        }
        InteropTarget previous = target;
        target = null;
        wrappedSource = null;
        if (previous != null) {
            SceneRetirement.retire(previous::close);
        }
        InteropTarget created = SceneInterop.exportTexture(current, InteropUsage.SAMPLE);
        if (created == null) {
            if (EXPORT_FAILURE_LOGGED.compareAndSet(false, true)) {
                MusicHud.getLogger(PublishedSceneTexture.class).warn(
                        "Scene interop: exporting a published texture to arc3d failed ({})",
                        current.getClass().getSimpleName());
            }
            return null;
        }
        target = created;
        wrappedSource = current;
        return target.arcImage();
    }

    /**
     * Drops the published image. The wrapper goes through the retirement queue because a recording
     * made before the drop may still sample it.
     */
    public synchronized void discard() {
        texture = null;
        InteropTarget previous = target;
        target = null;
        wrappedSource = null;
        if (previous != null) {
            SceneRetirement.retire(previous::close);
        }
    }

    public synchronized void release() {
        if (target != null) {
            target.close();
            target = null;
        }
        wrappedSource = null;
    }
}
