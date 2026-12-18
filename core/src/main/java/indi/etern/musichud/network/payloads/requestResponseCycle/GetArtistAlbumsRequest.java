package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.ArtistWorkPage;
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
public class GetArtistAlbumsRequest extends ApiRequestPayload {
    public static final ByteBufCodec<GetArtistAlbumsRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.LONG,
                    GetArtistAlbumsRequest::getId,
                    Codecs.INT,
                    GetArtistAlbumsRequest::getOffset,
                    GetArtistAlbumsRequest::new
            )
    );

    private final long id;
    private final int offset;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        private static final Logger logger = MusicHud.getLogger(GetArtistAlbumsRequest.class);

        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(GetArtistAlbumsRequest.class, CODEC, (request, player) -> {
                try {
                    ArtistWorkPage<Album> page = IMusicApiService.getInstance(ApiProvider.NCM)
                            .getArtistAlbums(request.getId(), request.getOffset(), player.getUUID());
                    return ResponseResult.of(new GetArtistAlbumsResponse(request.getId(), request.getOffset(),
                            MessagedResult.success(page)));
                } catch (Throwable e) {
                    logger.error("Failed to load albums of artist {} at offset {}",
                            request.getId(), request.getOffset(), e);
                    return ResponseResult.of(new GetArtistAlbumsResponse(request.getId(), request.getOffset(),
                            ServerApiErrors.fail(player, e, ArtistWorkPage.empty())));
                }
            });
        }
    }
}
