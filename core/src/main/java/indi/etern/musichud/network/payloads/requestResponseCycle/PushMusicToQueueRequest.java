package indi.etern.musichud.network.payloads.requestResponseCycle;

import indi.etern.musichud.beans.music.Traceable;
import indi.etern.musichud.interfaces.CommonRegister;
import indi.etern.musichud.interfaces.RegisterMark;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.Codecs;
import indi.etern.musichud.network.RequestHandlerRegistry;
import indi.etern.musichud.network.RequestResponseCodecs;
import indi.etern.musichud.network.ResponseResult;
import indi.etern.musichud.network.payloads.ApiRequestPayload;
import indi.etern.musichud.server.api.MusicPlayerServerService;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PushMusicToQueueRequest extends ApiRequestPayload {
    public static final ByteBufCodec<PushMusicToQueueRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Traceable.codec(Codecs.LONG),
                    PushMusicToQueueRequest::getMusic,
                    PushMusicToQueueRequest::new
            )
    );

    private final Traceable<Long> music;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        @Override
        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(PushMusicToQueueRequest.class, CODEC,
                    (request, player) -> ResponseResult.of(new PushMusicToQueueResponse(
                            MusicPlayerServerService.getInstance().pushMusicToQueue(request.getMusic(), player))));
        }
    }
}
