package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.UserCategoryPlaylists;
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

@Getter
@AllArgsConstructor
public class GetUserPlaylistRequest extends ApiRequestPayload {
    public static final ByteBufCodec<GetUserPlaylistRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.BOOL,
                    GetUserPlaylistRequest::isIgnoreCache,
                    GetUserPlaylistRequest::new
            )
    );

    private final boolean ignoreCache;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(GetUserPlaylistRequest.class, CODEC, (request, player) -> {
                try {
                    UserCategoryPlaylists playersUserPlaylists = IMusicApiService.getInstance(ApiProvider.NCM)
                            .getPlayersUserPlaylists(request.isIgnoreCache(), player.getUUID());
                    return ResponseResult.of(new GetUserPlaylistResponse(MessagedResult.success(playersUserPlaylists)));
                } catch (Exception e) {
                    MusicHud.getLogger(GetUserPlaylistRequest.class)
                            .error("Failed to load user playlists", e);
                    return ResponseResult.of(new GetUserPlaylistResponse(
                            ServerApiErrors.fail(player, e, UserCategoryPlaylists.EMPTY)));
                }
            });
        }
    }
}
