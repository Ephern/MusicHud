package indi.etern.musichud.client.ui.hud.renderer;

import indi.etern.musichud.client.ui.render.*;
import indi.etern.musichud.client.ui.render.pipeline.*;
import indi.etern.musichud.client.ui.render.text.*;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.audio.StreamAudioPlayer;
import indi.etern.musichud.client.ui.render.SceneStyle;
import indi.etern.musichud.client.ui.render.gpu.legacy.LegacyGuiTextures;
import indi.etern.musichud.connection.ConnectionStateMachine;
import indi.etern.musichud.interfaces.ClientConfig;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.util.Mth;

public class PlayingStatusRenderer implements RenderLayer {
    // From Lucide Icons
    public static final String LOADING_ICON_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/loader_circle.png";
    public static final String RETRYING_ICON_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/rotate_cw.png";
    public static final String ERROR_ICON_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/circle_x.png";
    public static final String PLAYING_CONNECTED_ICON_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/link.png";
    public static final String PLAYING_ISOLATED_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/unlink.png";
    public static final String MUTED_LOCATION = MusicHud.MOD_ID + ":textures/gui/icons/volume_x.png";
    private static final int ICON_TEXTURE_SIZE = 64;

    private final ClientConfig clientConfig = ClientConfig.getInstance();
    StreamAudioPlayer.Status status;
    @Getter
    private SceneStyle hudStyle;
    @Setter
    private boolean visibility = true;
    private String currentResourceLocation;

    public void configure(SceneStyle hudStyle) {
        this.hudStyle = hudStyle;
    }

    public void updateStatus(StreamAudioPlayer.Status status) {
        if (status != null) {
            this.status = status;
        }
        currentResourceLocation = switch (this.status) {
            case BUFFERING -> LOADING_ICON_LOCATION;
            case RETRYING -> RETRYING_ICON_LOCATION;
            case ERROR -> ERROR_ICON_LOCATION;
            default -> {
                if (clientConfig.getMuted()) {
                    yield MUTED_LOCATION;
                } else if (ConnectionStateMachine.getConnectStatus() == ConnectionStateMachine.ConnectStatus.CONNECTED) {
                    yield PLAYING_CONNECTED_ICON_LOCATION;
                } else {
                    yield PLAYING_ISOLATED_LOCATION;
                }
            }
        };
    }

    @Override
    public void render(SceneRenderContext hudRenderContext) {
        String icon = currentResourceLocation;
        if (hudStyle == null || hudStyle.getWidth() <= 0 || hudStyle.getHeight() <= 0) {
            return;
        }
        if (icon == null || !visibility) {
            return;
        }
        float rotationRadians;
        if (icon.equals(RETRYING_ICON_LOCATION) || icon.equals(LOADING_ICON_LOCATION)) {
            rotationRadians = (float) ((Math.PI * 2) * ((float) (System.currentTimeMillis() % 1000) / 1000));
        } else {
            rotationRadians = 0;
        }

        SceneStyle.AbsolutePosition absolutePosition = hudStyle.calcAbsolutePosition(hudRenderContext);
        float left = absolutePosition.x();
        float top = absolutePosition.y();
        float width = hudStyle.getWidth();
        float height = hudStyle.getHeight();
        float centerX = left + width * 0.5f;
        float centerY = top + height * 0.5f;
        int iconColor = Mth.floor(Math.clamp(hudStyle.calcAbsoluteAlpha(), 0f, 1f) * 255f) << 24 | 0xFFFFFF;

        SceneTextureRef texture = LegacyGuiTextures.resolve(icon, 0, 0, 0, 0, width, height);
        if (texture == null) {
            return;
        }

        hudRenderContext.nextStratum();
        hudStyle.pushClip(hudRenderContext);
        try {
            hudRenderContext.transform()
                    .translate(centerX, centerY)
                    .rotate(rotationRadians)
                    .translate(-centerX, -centerY)
                    .end(transforming -> hudRenderContext.submitTexturedQuad(
                            this, texture, hudRenderContext.currentPose(),
                            left, top, left + width, top + height,
                            0f, 0f, 1f, 1f, iconColor));
        } finally {
            hudStyle.popClip(hudRenderContext);
        }
    }

    public boolean isVisible() {
        return visibility && currentResourceLocation != null;
    }
}
