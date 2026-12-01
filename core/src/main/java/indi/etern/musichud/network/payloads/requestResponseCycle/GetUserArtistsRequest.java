package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.*;
import indi.etern.musichud.network.payloads.ApiRequestPayload;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.server.api.IMusicApiService;
import indi.etern.musichud.server.api.ServerApiErrors;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.LinkedHashSet;

@Getter
@AllArgsConstructor
public class GetUserArtistsRequest extends ApiRequestPayload {
    public static final ByteBufCodec<GetUserArtistsRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.BOOL,
                    GetUserArtistsRequest::isIgnoreCache,
                    GetUserArtistsRequest::new
            )
    );

    private final boolean ignoreCache;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(GetUserArtistsRequest.class, CODEC, (request, player) -> {
                try {
                    LinkedHashSet<Artist> playersUserArtists = IMusicApiService.getInstance(ApiProvider.NCM)
                            .getPlayersUserSubscribedArtists(request.isIgnoreCache(), player.getUUID());
                    return ResponseResult.of(new GetUserArtistsResponse(MessagedResult.success(playersUserArtists)));
                } catch (Exception e) {
                    MusicHud.getLogger(GetUserArtistsRequest.class)
                            .error("Failed to load user subscribed artists", e);
                    return ResponseResult.of(new GetUserArtistsResponse(
                            ServerApiErrors.fail(player, e, new LinkedHashSet<>(0))));
                }
            });
        }
    }
}
