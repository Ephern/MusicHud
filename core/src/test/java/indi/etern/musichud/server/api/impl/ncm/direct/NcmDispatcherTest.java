package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class NcmDispatcherTest {
    @Test
    void intelligentListUsesUpstreamPlaylistId() {
        JsonObject query = new JsonObject();
        query.addProperty("id", 123L);
        query.addProperty("pid", 456L);

        JsonObject data = NcmDispatcher.intelligentListData(query);

        assertEquals("fromPlayOne", data.get("type").getAsString());
        assertEquals(123L, data.get("songId").getAsLong());
        assertEquals(456L, data.get("playlistId").getAsLong());
        assertEquals(123L, data.get("startMusicId").getAsLong());
        assertEquals(1, data.get("count").getAsInt());
        assertFalse(data.has("pid"), "pid is a local query name, not the upstream field");
    }
}
