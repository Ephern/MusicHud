package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Playlist;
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
public class GetPlaylistDetailRequest extends ApiRequestPayload {
    public static final ByteBufCodec<GetPlaylistDetailRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.LONG,
                    GetPlaylistDetailRequest::getId,
                    Codecs.BOOL,
                    GetPlaylistDetailRequest::isIgnoreCache,
                    GetPlaylistDetailRequest::new
            )
    );

    private final long id;
    private final boolean ignoreCache;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        private static final Logger logger = MusicHud.getLogger(GetPlaylistDetailRequest.class);

        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(GetPlaylistDetailRequest.class, CODEC, (request, player) -> {
                try {
                    Playlist playlist = IMusicApiService.getInstance(ApiProvider.NCM)
                            .getPlaylistDetail(request.getId(), request.isIgnoreCache(), player.getUUID());
                    return ResponseResult.of(new GetPlaylistDetailResponse(MessagedResult.success(playlist)));
                } catch (Throwable e) {
                    logger.error("Failed to load playlist detail: {}", request.getId(), e);
                    return ResponseResult.of(new GetPlaylistDetailResponse(
                            ServerApiErrors.fail(player, e, Playlist.empty(request.getId()))));
                }
            });
        }
    }
}
