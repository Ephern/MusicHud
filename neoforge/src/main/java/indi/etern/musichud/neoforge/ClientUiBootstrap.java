package indi.etern.musichud.neoforge;

import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.VanillaSceneGraphics;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetReloadListener;
import indi.etern.musichud.interfaces.ClientConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/** Registers the ModernUI-backed HUD. Only loaded when {@code ModernUiSupport} reports availability. */
public final class ClientUiBootstrap {
    private static HudScene scene;
    private static ClientConfig clientConfig;

    private ClientUiBootstrap() {
    }

    static void registerReloadListener(IEventBus bus) {
        bus.addListener((AddClientReloadListenersEvent event) ->
                event.addListener(HudPresetReloadListener.ID, new HudPresetReloadListener()));
    }

    public static void ensureStarted() {
        if (scene != null) {
            return;
        }
        scene = HudScene.getInstance();
        clientConfig = ClientConfig.getInstance();
        NeoForge.EVENT_BUS.addListener(ClientUiBootstrap::onRenderGui);
        NeoForge.EVENT_BUS.addListener(ClientUiBootstrap::onRenderGuiLayer);
    }

    private static void onRenderGui(RenderGuiEvent.Pre event) {
        if (scene != null && !scene.isScreenOwnedPreview() && !clientConfig.getHudOnTop()) {
            renderFrame(event.getGuiGraphics());
        }
    }

    private static void onRenderGuiLayer(RenderGuiLayerEvent.Post event) {
        if (scene != null && !scene.isScreenOwnedPreview() && clientConfig.getHudOnTop()
                && event.getName().equals(VanillaGuiLayers.CAMERA_OVERLAYS)) {
            event.getGuiGraphics().nextStratum();
            renderFrame(event.getGuiGraphics());
        }
    }

    private static void renderFrame(GuiGraphicsExtractor graphics) {
        RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(graphics), scene);
    }
}
