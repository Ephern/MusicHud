package indi.etern.musichud.fabric.client;

import fuzs.forgeconfigapiport.fabric.api.neoforge.v4.NeoForgeModConfigEvents;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.server.packs.PackType;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.VanillaSceneGraphics;
import indi.etern.musichud.platform.mod.forgeConfig.config.ClientConfigDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.resources.ResourceLocation;

/** Registers the ModernUI-backed HUD. Only loaded when {@code ModernUiSupport} reports availability. */
public final class ClientUiBootstrap {
    private ClientUiBootstrap() {
    }

    private static final class Presets extends HudPresetReloadListener implements IdentifiableResourceReloadListener {
        @Override public ResourceLocation getFabricId() { return ID; }
    }

    public static void start() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new Presets());
        NeoForgeModConfigEvents.loading(MusicHud.MOD_ID).register((config) -> {
            if (config.getSpec() == ClientConfigDefinition.configure.getRight()) {
                HudScene scene = HudScene.getInstance();
                HudRenderCallback.EVENT.register((graphics, deltaTracker) -> {
                    if (!scene.isScreenOwnedPreview()) {
                        RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(graphics), scene);
                    }
                });
            }
        });
    }
}
