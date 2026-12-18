package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.RequestHandlerRegistry;
import indi.etern.musichud.network.RequestResponseCodecs;
import indi.etern.musichud.network.ResponseResult;
import indi.etern.musichud.network.payloads.ApiRequestPayload;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.server.api.ILoginApiService;
import indi.etern.musichud.server.api.ServerApiErrors;
import lombok.EqualsAndHashCode;
import org.apache.logging.log4j.Logger;

@EqualsAndHashCode(callSuper = true)
public class StartQRLoginRequest extends ApiRequestPayload {
    public static final StartQRLoginRequest REQUEST = new StartQRLoginRequest();
    public static final ByteBufCodec<StartQRLoginRequest> CODEC = RequestResponseCodecs.withCycleId(ByteBufCodec.unit(REQUEST));

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        private static final Logger logger = MusicHud.getLogger(StartQRLoginRequest.class);

        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(
                    StartQRLoginRequest.class, CODEC,
                    (request, player) -> {
                        try {
                            var qrLoginInfo = ILoginApiService.getInstance(ApiProvider.NCM).startQRLoginByPlayer(player);
                            return ResponseResult.of(new StartQRLoginResponse(
                                    MessagedResult.success(qrLoginInfo.data().qrimg())));
                        } catch (Throwable e) {
                            logger.error("Failed to start QR login for player: {}", player.getName(), e);
                            return ResponseResult.of(new StartQRLoginResponse(ServerApiErrors.fail(player, e, "")));
                        }
                    }
            );
        }
    }
}
