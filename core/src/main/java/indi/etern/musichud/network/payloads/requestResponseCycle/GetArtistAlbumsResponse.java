package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.Codecs;
import indi.etern.musichud.network.INetworkRegister;
import indi.etern.musichud.network.RequestResponseCodecs;
import indi.etern.musichud.network.RequestResponseManager;
import indi.etern.musichud.network.payloads.ApiResponsePayload;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class GetArtistAlbumsResponse extends ApiResponsePayload {
    public static final ByteBufCodec<GetArtistAlbumsResponse> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.LONG,
                    GetArtistAlbumsResponse::getArtistId,
                    Codecs.INT,
                    GetArtistAlbumsResponse::getOffset,
                    MessagedResult.codec(ArtistWorkPage.codec(Album.CODEC)),
                    GetArtistAlbumsResponse::getResult,
                    GetArtistAlbumsResponse::new
            )
    );

    private final long artistId;
    private final int offset;
    private final MessagedResult<ArtistWorkPage<Album>> result;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            INetworkRegister.getInstance().autoRegisterPayload(
                    GetArtistAlbumsResponse.class, CODEC,
                    (response, player) -> RequestResponseManager.complete(response)
            );
        }
    }
}
