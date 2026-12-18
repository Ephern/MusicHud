package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import indi.etern.musichud.client.ui.render.gpu.SceneSampling;
import indi.etern.musichud.client.ui.render.pipeline.SceneTextureRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Resolves texture-manager textures for GUI-space quads. */
public final class BlazeGuiTextures {
    private BlazeGuiTextures() {
    }

    /**
     * @param sourceWidth  sampled region width in layout pixels, or {@code <= 0} for the full texture
     * @param sourceHeight sampled region height in layout pixels, or {@code <= 0} for the full texture
     * @param layoutWidth  nominal layout width (for example 64 for a skin), or {@code <= 0} to use the texture size
     * @param layoutHeight nominal layout height, or {@code <= 0} to use the texture size
     * @param destinationWidth  destination size in GUI units
     * @param destinationHeight destination size in GUI units
     */
    public static @Nullable SceneTextureRef resolve(String path, int sourceWidth, int sourceHeight,
                                                    int layoutWidth, int layoutHeight,
                                                    float destinationWidth, float destinationHeight) {
        if (path == null || destinationWidth <= 0f || destinationHeight <= 0f) {
            return null;
        }
        Identifier location;
        try {
            location = Identifier.parse(path);
        } catch (RuntimeException invalid) {
            return null;
        }
        TextureHandle texture = TextureSampling.textureOf(location);
        if (texture == null) return null;
        GpuTextureView view = texture.textureView();
        if (view == null) return null;
        GpuTexture gpu = view.texture();
        if (gpu == null) return null;
        int width = gpu.getWidth(0);
        int height = gpu.getHeight(0);
        if (width < 1 || height < 1) return null;
        // Region sizes are layout-relative, so HD skins scale to the same UV rectangle.
        float texelsWide = sourceWidth > 0 && layoutWidth > 0
                ? sourceWidth * width / (float) layoutWidth : width;
        float texelsHigh = sourceHeight > 0 && layoutHeight > 0
                ? sourceHeight * height / (float) layoutHeight : height;
        float guiScale = guiScale();
        SceneSampling sampling = TextureSampling.selectSampling(texelsWide, texelsHigh,
                destinationWidth * guiScale, destinationHeight * guiScale);
        if (sampling == SceneSampling.LINEAR) {
            TextureSampling.prepareMips(texture);
        }
        return new GpuTextureViewRef(view, sampling);
    }

    private static float guiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null) {
            return 1f;
        }
        Window window = minecraft.getWindow();
        //noinspection ConstantValue
        return window == null ? 1f : Math.max(1f, window.getGuiScale());
    }
}
