package indi.etern.musichud.client.ui.render.gpu;

/**
 * Exposes the baked GUI background to the UI thread. The bake target is reused across frames, so its
 * wrapper stays valid until the background size changes.
 */
public final class MinecraftBackgroundTexture {
    private static final PublishedSceneTexture TEXTURE = new PublishedSceneTexture();

    private MinecraftBackgroundTexture() {
    }

    public static void publish(SceneGpuTexture baked) {
        TEXTURE.publish(baked);
    }

    public static void clear() {
        TEXTURE.publish(null);
    }

    public static PublishedSceneTexture background() {
        return TEXTURE;
    }
}
