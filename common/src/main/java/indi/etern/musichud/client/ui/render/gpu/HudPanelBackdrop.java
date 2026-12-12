package indi.etern.musichud.client.ui.render.gpu;

import icyllis.arc3d.core.Rect2i;
import icyllis.arc3d.sketch.Image;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared state between the HUD config panels (UI thread) and their backdrop blur (render thread).
 * Every panel registers the region it wants blurred; the renderer blurs the union once and each
 * panel samples its own sub-rect.
 */
public final class HudPanelBackdrop {
    public record Region(int left, int top, int width, int height, float radius, float sigma) {
    }

    private static final Map<Object, Region> REGIONS = new ConcurrentHashMap<>();
    private static final PublishedSceneTexture TEXTURE = new PublishedSceneTexture();
    private static final PublishedSceneTexture SCENE = new PublishedSceneTexture();
    private static volatile Rect2i captured;

    private HudPanelBackdrop() {
    }

    /** UI thread: the panel wants this device rect blurred on the next render pass. */
    public static void request(Object owner, int left, int top, int width, int height,
                               float radius, float sigma) {
        if (width < 1 || height < 1 || !(sigma > 0f)) {
            REGIONS.remove(owner);
            return;
        }
        REGIONS.put(owner, new Region(left, top, width, height, radius, sigma));
    }

    /** UI thread: the panel no longer needs a backdrop. */
    public static void remove(Object owner) {
        REGIONS.remove(owner);
    }

    public static void clear() {
        REGIONS.clear();
        captured = null;
        TEXTURE.discard();
        discardScene();
    }

    static void publishScene(SceneGpuTexture texture) {
        SCENE.publish(texture);
    }

    public static void discardScene() {
        SCENE.discard();
    }

    /** Only the editor publishes an unblurred full-window image. Ignore stale sizes during resize. */
    public static @Nullable Image scene(int width, int height) {
        Image image = SCENE.image();
        return image != null && image.getWidth() == width && image.getHeight() == height ? image : null;
    }

    /** Render thread: the union of every registered region, {@code null} when none is visible. */
    public static @Nullable Region union() {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;
        float radius = 0f;
        float sigma = 0f;
        for (Region region : REGIONS.values()) {
            left = Math.min(left, region.left());
            top = Math.min(top, region.top());
            right = Math.max(right, region.left() + region.width());
            bottom = Math.max(bottom, region.top() + region.height());
            radius = Math.max(radius, region.radius());
            sigma = Math.max(sigma, region.sigma());
        }
        if (right <= left || bottom <= top) {
            return null;
        }
        return new Region(left, top, right - left, bottom - top, radius, sigma);
    }

    /** Render thread: publishes the blurred result and the device rect it covers. */
    public static void publish(@Nullable SceneGpuTexture texture, @Nullable Rect2i covered) {
        captured = covered;
        TEXTURE.publish(texture);
    }

    /** UI thread: the blurred texture, mapped by {@link #covered()}. */
    public static @Nullable Image image() {
        return TEXTURE.image();
    }

    /** UI thread: where the image's top-left pixel lands in device space. */
    public static @Nullable Rect2i covered() {
        return captured;
    }
}
