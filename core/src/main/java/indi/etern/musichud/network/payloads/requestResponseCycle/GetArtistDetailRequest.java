package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.Codecs;
import indi.etern.musichud.network.RequestHandlerRegistry;
import indi.etern.musichud.network.RequestResponseCodecs;
import indi.etern.musichud.network.ResponseResult;
import indi.etern.musichud.network.payloads.ApiRequestPayload;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.server.api.IMusicApiService;
import indi.etern.musichud.server.api.ServerApiErrors;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.logging.log4j.Logger;

@Getter
@AllArgsConstructor
public class GetArtistDetailRequest extends ApiRequestPayload {
    public static final ByteBufCodec<GetArtistDetailRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.LONG,
                    GetArtistDetailRequest::getId,
                    GetArtistDetailRequest::new
            )
    );

    private final long id;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        private static final Logger logger = MusicHud.getLogger(GetArtistDetailRequest.class);

        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(GetArtistDetailRequest.class, CODEC, (request, player) -> {
                try {
                    Artist artist = IMusicApiService.getInstance(ApiProvider.NCM)
                            .getArtistDetail(request.getId(), player.getUUID());
                    return ResponseResult.of(new GetArtistDetailResponse(MessagedResult.success(artist)));
                } catch (Throwable e) {
                    logger.error("Failed to load artist detail: {}", request.getId(), e);
                    return ResponseResult.of(new GetArtistDetailResponse(
                            ServerApiErrors.fail(player, e, Artist.UNKNOWN)));
                }
            });
        }
    }
}
