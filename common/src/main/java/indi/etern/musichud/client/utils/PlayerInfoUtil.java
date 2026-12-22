package indi.etern.musichud.client.utils;

import indi.etern.musichud.connection.ConnectionStateMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class PlayerInfoUtil {
    public static PlayerInfo getPlayerInfoByUUID(UUID uuid) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener connection = minecraft.getConnection();
        if (connection == null) {
            // The world may be absent during disconnect.
            return null;
        }
        return connection.getPlayerInfo(uuid);
    }

    public static Identifier getPlayerSkin(PlayerInfo playerInfo) {
        if (playerInfo == null) {
            if (Minecraft.getInstance().getCurrentServer() == null
                    || ConnectionStateMachine.getConnectStatus() != ConnectionStateMachine.ConnectStatus.CONNECTED) {
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null) {
                    return player.getSkin().body().texturePath();
                }
            }
        } else {
            return playerInfo.getSkin().body().texturePath();
        }
        return null;
    }

    /** Skin texture path as {@code "namespace:path"} so the HUD layer only needs strings. */
    public static @Nullable String getPlayerSkinPath(PlayerInfo playerInfo) {
        Identifier location = getPlayerSkin(playerInfo);
        return location == null ? null : location.toString();
    }

    public static UUID getSelfUUID() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? null : player.getUUID();
    }
}
