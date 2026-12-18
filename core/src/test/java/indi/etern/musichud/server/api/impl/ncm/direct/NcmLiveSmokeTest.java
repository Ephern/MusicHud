package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.etern.musichud.beans.music.LyricInfo;
import indi.etern.musichud.server.api.ILoginApiService;
import indi.etern.musichud.server.api.impl.ncm.ApiServerEndpointsMeta;
import indi.etern.musichud.server.api.impl.ncm.LoginApiService;
import indi.etern.musichud.server.api.impl.ncm.MusicApiService;
import indi.etern.musichud.utils.http.ApiClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

// Live upstream smoke test. Enable manually: MUSICHUD_LIVE_TEST=1 (and core test task).
@TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class NcmLiveSmokeTest {
    private static String anonymousCookie;
    private static long firstSongId;

    @BeforeEach
    void checkEnabled() {
        org.junit.jupiter.api.Assumptions.assumeTrue("1".equals(System.getenv("MUSICHUD_LIVE_TEST")),
                "disabled: set MUSICHUD_LIVE_TEST=1");
    }

    @Test
    @Order(1)
    void anonymousRegisterXeapi() {
        LoginApiService.AnonymousLoginData response = ApiClient.post(
                ApiServerEndpointsMeta.Login.ANONYMOUS, null, null);
        assertNotNull(response);
        assertEquals(200, response.code(), response.toString());
        assertNotNull(response.cookie());
        assertTrue(response.cookie().contains("MUSIC_A="), response.cookie());
        anonymousCookie = response.cookie();
    }

    @Test
    @Order(2)
    void qrKeyEapiAndCreateLocal() {
        LoginApiService.QRLoginResponseInfo key = ApiClient.get(
                ApiServerEndpointsMeta.Login.QrCode.KEY, null);
        assertNotNull(key);
        assertNotNull(key.data());
        assertFalse(key.data().unikey() == null || key.data().unikey().isBlank(), key.toString());
        ILoginApiService.QRLoginData created = ApiClient.post(
                ApiServerEndpointsMeta.Login.QrCode.GENERATE,
                Map.of("key", key.data().unikey(), "qrimg", true), null);
        assertNotNull(created.data());
        assertTrue(created.data().qrurl().contains("codekey="));
        assertTrue(created.data().qrimg().startsWith("data:image/png;base64,"));
    }

    @Test
    @Order(3)
    void cloudSearchEapi() {
        String body = ApiClient.post(ApiServerEndpointsMeta.Search.CLOUD,
                Map.of("keywords", "稻香", "limit", 3, "offset", 0, "type", 1), null);
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        assertEquals(200, json.get("code").getAsInt(), body);
        assertFalse(json.getAsJsonObject("result").getAsJsonArray("songs").isEmpty(), body);
        firstSongId = json.getAsJsonObject("result").getAsJsonArray("songs").get(0).getAsJsonObject().get("id").getAsLong();
    }

    @Test
    @Order(4)
    void songDetailWeapi() {
        MusicApiService.MusicDetailsResponse response = ApiClient.post(ApiServerEndpointsMeta.Music.DETAIL,
                Map.of("ids", String.valueOf(firstSongId)), anonymousCookie);
        assertNotNull(response);
        assertNotNull(response.musicDetails());
        assertFalse(response.musicDetails().isEmpty());
    }

    @Test
    @Order(5)
    void lyricNewEapi() {
        LyricInfo lyric = ApiClient.post(ApiServerEndpointsMeta.Music.WORD_BY_WORD_LYRIC,
                Map.of("id", firstSongId), anonymousCookie);
        assertNotNull(lyric);
        assertEquals(200, lyric.getCode());
    }

    @Test
    @Order(6)
    void songUrlV1Xeapi() {
        MusicApiService.GetDirectResourceUrlResponse response = ApiClient.post(ApiServerEndpointsMeta.Music.URL,
                Map.of("id", firstSongId, "unblock", false, "level", "standard"), anonymousCookie);
        assertNotNull(response);
        assertEquals(200, response.code());
        assertNotNull(response.data());
        assertFalse(response.data().isEmpty());
    }

    @Test
    @Order(7)
    void userPlaylistWeapi() {
        String body = ApiClient.post(ApiServerEndpointsMeta.Search.CLOUD,
                Map.of("keywords", "周杰伦", "limit", 1, "offset", 0, "type", 1002), null);
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        long uid = json.getAsJsonObject("result").getAsJsonArray("userprofiles").get(0).getAsJsonObject().get("userId").getAsLong();
        MusicApiService.PlaylistsResponse response = ApiClient.post(ApiServerEndpointsMeta.User.PLAYLIST,
                Map.of("uid", uid), anonymousCookie);
        assertNotNull(response);
        assertEquals(200, response.code());
    }

    @Test
    @Order(8)
    void artistAlbumsWeapi() {
        MusicApiService.GetArtistAlbumsResponse response = ApiClient.post(ApiServerEndpointsMeta.Artist.ALBUMS,
                Map.of("id", 6452L, "limit", 2, "offset", 0), anonymousCookie);
        assertNotNull(response);
        assertEquals(200, response.code());
        assertNotNull(response.hotAlbums());
        assertEquals(2, response.hotAlbums().size());
        assertTrue(response.more());
        var album = response.hotAlbums().getFirst();
        assertNotEquals(0, album.getId());
        assertFalse(album.getName().isBlank());
        assertFalse(album.getPicUrl().isBlank());
        assertFalse(album.getArtists().isEmpty());
    }

    @Test
    @Order(9)
    void artistAlbumsDefaultPagination() {
        MusicApiService.GetArtistAlbumsResponse response = ApiClient.post(ApiServerEndpointsMeta.Artist.ALBUMS,
                Map.of("id", 6452L), anonymousCookie);
        assertNotNull(response);
        assertEquals(200, response.code());
        assertNotNull(response.hotAlbums());
        assertFalse(response.hotAlbums().isEmpty());
        assertTrue(response.hotAlbums().size() <= 30);
    }
}
