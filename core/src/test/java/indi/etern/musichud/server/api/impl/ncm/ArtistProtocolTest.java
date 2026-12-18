package indi.etern.musichud.server.api.impl.ncm;

import indi.etern.musichud.beans.music.*;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.payloads.ApiPayload;
import indi.etern.musichud.network.payloads.requestResponseCycle.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ArtistProtocolTest {
    private static <T extends ApiPayload> T roundTrip(ByteBufCodec<T> codec, T source) {
        source.setRequestId(UUID.randomUUID());
        ByteBuf buf = Unpooled.buffer();
        try {
            codec.encode(buf, source);
            T result = codec.decode(buf);
            assertEquals(source.getRequestId(), result.getRequestId());
            assertEquals(0, buf.readableBytes());
            return result;
        } finally {
            buf.release();
        }
    }

    @Test
    void trackOrderingAndCursor() {
        for (ArtistWorkOrder order : ArtistWorkOrder.values()) {
            var request = roundTrip(GetArtistMoreMusicRequest.CODEC, new GetArtistMoreMusicRequest(35, 50, order));
            assertEquals(order, request.getOrder());
            assertEquals(50, request.getOffset());
        }
        MusicDetail first = MusicDetail.of(4, "first", 100, List.of(), Album.NONE);
        MusicDetail second = MusicDetail.of(9, "second", 200, List.of(), Album.NONE);
        var ordered = MusicApiService.inArtistOrder(List.of(4L, 1L, 9L), List.of(second, first));
        assertEquals(List.of(first, second), ordered);
        var result = roundTrip(GetArtistMoreMusicResponse.CODEC, new GetArtistMoreMusicResponse(35, 50,
                MessagedResult.success(new ArtistWorkPage<>(ordered, 53, true)))).getResult().extraData();
        assertEquals(53, result.nextOffset());
        assertTrue(result.more());
        assertEquals(List.of(4L, 9L), result.items().stream().map(MusicDetail::getId).toList());
    }

    @Test
    void albumPaging() {
        var request = roundTrip(GetArtistAlbumsRequest.CODEC, new GetArtistAlbumsRequest(35, 30));
        assertEquals(35, request.getId());
        assertEquals(30, request.getOffset());
        var result = roundTrip(GetArtistAlbumsResponse.CODEC, new GetArtistAlbumsResponse(35, 30,
                MessagedResult.success(new ArtistWorkPage<>(List.of(Album.empty(12)), 31, false)))).getResult().extraData();
        assertEquals(31, result.nextOffset());
        assertEquals(12, result.items().getFirst().getId());
        assertFalse(result.more());
    }
}
