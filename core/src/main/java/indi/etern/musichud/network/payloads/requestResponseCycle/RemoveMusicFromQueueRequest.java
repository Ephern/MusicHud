package indi.etern.musichud.network.payloads.requestResponseCycle;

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

import java.util.UUID;

@Getter
@AllArgsConstructor
public class RemoveMusicFromQueueRequest extends ApiRequestPayload {
    public static final ByteBufCodec<RemoveMusicFromQueueRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(
                    Codecs.LONG,
                    RemoveMusicFromQueueRequest::getId,
                    Codecs.UUID,
                    RemoveMusicFromQueueRequest::getQueueUniqueID,
                    RemoveMusicFromQueueRequest::new
            )
    );

    private final long id;
    private final UUID queueUniqueID;

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        @Override
        public void register() {
            RequestHandlerRegistry.autoRegisterPayload(RemoveMusicFromQueueRequest.class, CODEC,
                    (request, player) -> ResponseResult.of(new RemoveMusicFromQueueResponse(
                            MusicPlayerServerService.getInstance()
                                    .removeMusicDetailFromQueue(request.getId(), request.getQueueUniqueID(), player.getUUID()))));
        }
    }
}
