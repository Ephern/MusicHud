package indi.etern.musichud.fabric.client;

import fuzs.forgeconfigapiport.fabric.api.v5.ModConfigEvents;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import indi.etern.musichud.interfaces.ClientConfig;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.server.packs.PackType;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.VanillaSceneGraphics;
import indi.etern.musichud.platform.mod.forgeConfig.config.ClientConfigDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
        ModConfigEvents.loading(MusicHud.MOD_ID).register((config) -> {
            if (config.getSpec() == ClientConfigDefinition.configure.getRight()) {
                HudScene scene = HudScene.getInstance();
                ClientConfig clientConfig = ClientConfig.getInstance();
                HudElementRegistry.addFirst(
                        ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "main_hud"),
                        (graphics, deltaTracker) -> {
                            if (clientConfig.getHudOnTop() || scene.isScreenOwnedPreview()) {
                                return;
                            }
                            RenderRuntime.getInstance()
                                    .renderFrame(new VanillaSceneGraphics(graphics), scene);
                        }
                );
                HudElementRegistry.attachElementAfter(
                        VanillaHudElements.MISC_OVERLAYS,
                        ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "main_hud_top"),
                        (graphics, deltaTracker) -> {
                            if (!clientConfig.getHudOnTop() || scene.isScreenOwnedPreview()) {
                                return;
                            }
                            graphics.nextStratum();
                            RenderRuntime.getInstance()
                                    .renderFrame(new VanillaSceneGraphics(graphics), scene);
                        }
                );
            }
        });
    }
}
