package indi.etern.musichud.client.ui.hud.layout.doc;

import com.google.gson.JsonParser;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.HashMap;

public class HudPresetReloadListener extends SimplePreparableReloadListener<HudPresetResources> {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "hud_presets");

    @Override
    @NotNull
    protected HudPresetResources prepare(ResourceManager manager, @Nullable ProfilerFiller profiler) {
        var files = new HashMap<String, HudPresetResources.Source>();
        manager.listResources("hud/layout", id -> id.getNamespace().equals(MusicHud.MOD_ID)
                && id.getPath().endsWith(".json")).forEach((id, resource) -> {
            String pack = resource.sourcePackId();
            try (var reader = resource.openAsReader()) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                files.put(id.getPath(), new HudPresetResources.Source(id.getPath(), pack, json));
            } catch (IOException | RuntimeException ex) {
                MusicHud.getLogger(HudPresetReloadListener.class).warn("Invalid HUD preset {} from {}", id, pack, ex);
            }
        });
        return new HudPresetResources(files);
    }

    @Override
    protected void apply(@NotNull HudPresetResources next, @NotNull ResourceManager manager, @NotNull ProfilerFiller profiler) {
        HudPresetResources.publish(next);
        HudScene.onPresetsReloaded();
    }
}
