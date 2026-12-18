package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.api.SearchType;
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
import org.apache.logging.log4j.Logger;

import java.util.List;

@Getter
@AllArgsConstructor
public class SearchRequest extends ApiRequestPayload {
    public static final ByteBufCodec<SearchRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.STRING_UTF8,
                    SearchRequest::getQuery,
                    Codecs.ofEnum(SearchType.class),
                    SearchRequest::getSearchType,
                    Codecs.INT,
                    SearchRequest::getOffset,
                    SearchRequest::new
            )
    );

    private final String query;
    private final SearchType searchType;
    private final int offset;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        private static final Logger logger = MusicHud.getLogger(SearchRequest.class);

        @Override
        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(SearchRequest.class, CODEC, (message, player) -> {
                IMusicApiService musicApiService = IMusicApiService.getInstance(ApiProvider.NCM);
                final int offset1 = message.getOffset();
                try {
                    return switch (message.getSearchType()) {
                        case ARTIST -> ResponseResult.of(new SearchArtistsResponse(offset1,
                                MessagedResult.success(musicApiService.searchArtists(message.getQuery(), offset1))));
                        case ALBUM -> ResponseResult.of(new SearchAlbumsResponse(offset1,
                                MessagedResult.success(musicApiService.searchAlbums(message.getQuery(), offset1))));
                        case PLAYLIST -> ResponseResult.of(new SearchPlaylistsResponse(offset1,
                                MessagedResult.success(musicApiService.searchPlaylists(message.getQuery(), offset1))));
                        default -> ResponseResult.of(new SearchMusicResponse(offset1,
                                MessagedResult.success(musicApiService.searchMusic(message.getQuery(), offset1))));
                    };
                } catch (Throwable e) {
                    logger.error("Search failed: type={}, query={}, offset={}",
                            message.getSearchType(), message.getQuery(), offset1, e);
                    return switch (message.getSearchType()) {
                        case ARTIST -> ResponseResult.of(new SearchArtistsResponse(offset1,
                                ServerApiErrors.fail(player, e, List.of())));
                        case ALBUM -> ResponseResult.of(new SearchAlbumsResponse(offset1,
                                ServerApiErrors.fail(player, e, List.of())));
                        case PLAYLIST -> ResponseResult.of(new SearchPlaylistsResponse(offset1,
                                ServerApiErrors.fail(player, e, List.of())));
                        default -> ResponseResult.of(new SearchMusicResponse(offset1,
                                ServerApiErrors.fail(player, e, List.of())));
                    };
                }
            });
        }
    }
}
