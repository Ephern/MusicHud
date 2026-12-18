package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;

/** Cached samplers for scene and UI textures; 1.21.11 selects filtering at bind time. */
public final class SceneSamplers {
    private SceneSamplers() {
    }

    public static GpuSampler linearClamp() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true);
    }

    public static GpuSampler linearClampSingleLevel() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, false);
    }

    public static GpuSampler nearestClamp() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
    }
}
