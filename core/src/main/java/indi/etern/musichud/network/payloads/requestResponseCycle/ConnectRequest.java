package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.RuntimeFlags;
import indi.etern.musichud.Version;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.INetworkRegister;
import indi.etern.musichud.network.IServerNetworkService;
import indi.etern.musichud.network.payloads.C2SPayload;
import indi.etern.musichud.platform.Environment;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.utils.ServerDataPacketVThreadExecutor;

import java.util.List;

public record ConnectRequest(Version clientVersion) implements C2SPayload {
    public static final ByteBufCodec<ConnectRequest> CODEC =
            ByteBufCodec.composite(Version.PACKET_CODEC, ConnectRequest::clientVersion, ConnectRequest::new);

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            INetworkRegister.getInstance().autoRegisterPayload(
                    ConnectRequest.class, CODEC,
                    ServerDataPacketVThreadExecutor.execute((startQRLoginRequest, player) -> {
                        boolean compatible = Version.compatibleWith(startQRLoginRequest.clientVersion());
                        if (MusicHud.getCurrentEnvironment().getSide() == Environment.Side.CLIENT && !RuntimeFlags.isClientUiAvailable()) {
                            // No client UI: keep the integrated server inert and let the client
                            // fall back to isolated mode on timeout.
                            return;
                        }
                        ConnectResponse response = new ConnectResponse(compatible, Version.current, List.of(ApiProvider.NCM));
                        IServerNetworkService.getInstance().sendToPlayer(player, response);
                        // Player data is NOT joined here: the client confirms the connection
                        // with ConfirmConnectRequest before joinUnlogged() is called.
                    })
            );
        }
    }
}