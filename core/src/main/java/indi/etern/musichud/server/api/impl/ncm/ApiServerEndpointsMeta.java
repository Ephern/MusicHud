package indi.etern.musichud.server.api.impl.ncm;

import com.google.gson.reflect.TypeToken;
import indi.etern.musichud.beans.music.LyricInfo;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.beans.music.PlaylistResponse;
import indi.etern.musichud.server.api.UrlMeta;

import java.util.Set;

/**
 * Endpoint table for the in-process NCM client. The path is only a dispatcher key now;
 * requests go straight to Netease through {@code impl/ncm/direct}.
 */
@SuppressWarnings("SpellCheckingInspection")
public class ApiServerEndpointsMeta {
    /** Only QR, SMS-code and anonymous login are verified working. */
    public static class Login {
        public static final UrlMeta<LoginApiService.PhoneLoginResponse> PHONE = new UrlMeta<>(
                "/login/cellphone",
                Set.of("phone"),
                Set.of("md5_password", "captcha", "countrycode"),
                false,
                false,
                false,
                false,
                null,
                LoginApiService.PhoneLoginResponse.class);
        public static final UrlMeta<LoginApiService.RefreshCookieResponse> REFRESH = new UrlMeta<>(
                "/login/refresh",
                null,
                null,
                false,
                false, false,
                true,
                Set.of(200),
                LoginApiService.RefreshCookieResponse.class);
        public static final UrlMeta<LoginApiService.AnonymousLoginData> ANONYMOUS = new UrlMeta<>(
                "/register/anonimous",
                null,
                null,
                true,
                false,
                true,
                true,
                Set.of(200),
                LoginApiService.AnonymousLoginData.class);

        public static class QrCode {
            public static final UrlMeta<LoginApiService.QRLoginResponseInfo> KEY = new UrlMeta<>(
                    "/login/qr/key",
                    null,
                    null,
                    true,
                    false,
                    false,
                    true,
                    Set.of(200),
                    LoginApiService.QRLoginResponseInfo.class);
            public static final UrlMeta<LoginApiService.QRLoginData> GENERATE = new UrlMeta<>(
                    "/login/qr/create",
                    Set.of("key"),
                    Set.of("qrimg"),
                    true,
                    false,
                    false,
                    true,
                    Set.of(200),
                    LoginApiService.QRLoginData.class);
            public static final UrlMeta<LoginApiService.QRLoginStatus> CHECK = new UrlMeta<>(
                    "/login/qr/check",
                    Set.of("key"),
                    null,
                    true,
                    true,
                    false,
                    false,
                    Set.of(200),
                    LoginApiService.QRLoginStatus.class);
        }

        public static class DeviceCode {
            public static final UrlMeta<LoginApiService.SendValidationCodeResponse> SENT = new UrlMeta<>(
                    "/captcha/sent",
                    Set.of("phone"),
                    Set.of("ctcode"),
                    false,
                    false,
                    false,
                    true,
                    Set.of(200),
                    LoginApiService.SendValidationCodeResponse.class);
        }
    }

    public static class User {
        public static final UrlMeta<LoginApiService.AccountDetail> ACCOUNT = new UrlMeta<>(
                "/user/account",
                null,
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                LoginApiService.AccountDetail.class);
        public static final UrlMeta<LoginApiService.VipDetail> VIP_DETAIL = new UrlMeta<>(
                "/vip/growthpoint",
                null,
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                LoginApiService.VipDetail.class);
        public static final UrlMeta<MusicApiService.PlaylistsResponse> PLAYLIST = new UrlMeta<>(
                "/user/playlist",
                Set.of("uid"),
                Set.of("limit"/*default:30*/, "offset"),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.PlaylistsResponse.class);
        public static final UrlMeta<MusicApiService.PlaylistsResponse> CREATED_PLAYLIST = new UrlMeta<>(
                "/user/playlist/create",
                Set.of("uid"),
                Set.of("limit"/*default:100*/, "offset"),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.PlaylistsResponse.class);
        public static final UrlMeta<MusicApiService.PlaylistsResponse> SUBSCRIBED_PLAYLIST = new UrlMeta<>(
                "/user/playlist/collect",
                Set.of("uid"),
                Set.of("limit"/*default:100*/, "offset"),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.PlaylistsResponse.class);
        public static final UrlMeta<String> DJ = new UrlMeta<>(
                "/user/dj",
                Set.of("uid"),
                null,
                false,
                false,
                false,
                true,
                Set.of(200),
                String.class);
        public static final UrlMeta<MusicApiService.UserSubscribedArtistResponse> SUBSCRIBED_ARTISTS = new UrlMeta<>(
                "/artist/sublist",
                null,
                Set.of("limit"/*default:25*/, "offset"),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.UserSubscribedArtistResponse.class);
        public static final UrlMeta<MusicApiService.UserSubscribedAlbumResponse> SUBSCRIBED_ALBUMS = new UrlMeta<>(
                "/album/sublist",
                null,
                Set.of("limit"/*default:25*/, "offset"),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.UserSubscribedAlbumResponse.class);
        public static final UrlMeta<String> RECORD = new UrlMeta<>(
                "/user/record",
                Set.of("uid"),
                Set.of("type"/*1:week, 0:all*/),
                true,
                false,
                false,
                true,
                Set.of(200),
                String.class);
        public static final UrlMeta<MusicApiService.RecentRecordResponse<MusicDetail>> RECENT_TRACK = new UrlMeta<>(
                "/record/recent/song",
                Set.of("limit"/*official: 300*/),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                new TypeToken<MusicApiService.RecentRecordResponse<MusicDetail>>() {
                }.getType());
        public static final UrlMeta<MusicApiService.RecentRecordResponse<indi.etern.musichud.beans.music.Playlist>> RECENT_PLAYLIST = new UrlMeta<>(
                "/record/recent/playlist",
                Set.of("limit"/*official: 300*/),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                new TypeToken<MusicApiService.RecentRecordResponse<indi.etern.musichud.beans.music.Playlist>>() {
                }.getType());
        public static final UrlMeta<MusicApiService.RecentRecordResponse<indi.etern.musichud.beans.music.Album>> RECENT_ALBUM = new UrlMeta<>(
                "/record/recent/album",
                Set.of("limit"/*official: 300*/),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                new TypeToken<MusicApiService.RecentRecordResponse<indi.etern.musichud.beans.music.Album>>() {
                }.getType());
        public static final UrlMeta<MusicApiService.CodeAndMessageResponse> SCROBBLE = new UrlMeta<>(
                "/scrobble/v1",
                Set.of("id", "time"/*in seccond*/),
                Set.of("sourceid", "source"/*list*/, "name", "artist", "bitrate"/*320*/, "level"/*exhigh*/, "total"/*in second*/),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.CodeAndMessageResponse.class
        );

        public static class Cloud {
            public static final UrlMeta<MusicApiService.CloudListResponse> LIST = new UrlMeta<>(
                    "/user/cloud",
                    null,
                    Set.of("limit"/*default:30*/, "offset"),
                    true,
                    false,
                    false,
                    true,
                    Set.of(200),
                    MusicApiService.CloudListResponse.class);
            public static final UrlMeta<MusicApiService.CodeAndMessageResponse> DELETE = new UrlMeta<>(
                    "/user/cloud/del",
                    Set.of("id"/*split with comma*/),
                    null,
                    true,
                    false,
                    false,
                    true,
                    Set.of(200),
                    MusicApiService.CodeAndMessageResponse.class);
            public static final UrlMeta<MusicApiService.UploadTokenResponse> NEW_UPLOAD_TASK = new UrlMeta<>(
                    "/cloud/upload/token",
                    Set.of("cookie", "md5", "fileSize", "filename"),
                    null,
                    true,
                    false,
                    false,
                    true,
                    Set.of(200),
                    MusicApiService.UploadTokenResponse.class);
            public static final UrlMeta<MusicApiService.CompleteUploadResponse> COMPLETE_UPLOADED_META = new UrlMeta<>(
                    "/cloud/upload/complete",
                    Set.of("cookie", "songId"/*string*/, "resourceId"/*string*/, "md5", "filename"),
                    Set.of("song"/*name*/, "artist"/*name split with comma?*/, "album"/*name*/),
                    true,
                    false,
                    false,
                    false, // no auto-retry: publish is slow/fragile, retries only pile onto a stuck API server
                    Set.of(200),
                    MusicApiService.CompleteUploadResponse.class);
        }
    }

    public static class Artist {
        public static final UrlMeta<MusicApiService.GetArtistDetailResponse> DETAIL = new UrlMeta<>(
                "/artist/detail",
                Set.of("id"),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.GetArtistDetailResponse.class);
        public static final UrlMeta<MusicApiService.GetArtistMusicResponse> ALL_SONGS = new UrlMeta<>(
                "/artist/songs",
                Set.of("id"),
                Set.of("limit"/*default:50*/, "offset", "order"/* hot|time */),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.GetArtistMusicResponse.class);
        public static final UrlMeta<MusicApiService.GetArtistAlbumsResponse> ALBUMS = new UrlMeta<>(
                "/artist/album",
                Set.of("id"),
                Set.of("limit"/*default:30*/, "offset"/*default:0*/),
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.GetArtistAlbumsResponse.class);
        public static final UrlMeta<MusicApiService.CodeAndMessageResponse> MODIFY_SUBSCRIBE = new UrlMeta<>(
                "/artist/sub",
                Set.of("t"/*operation type: 1(subscribe)|2(unsubscribe)*/, "id"/*artistId*/),
                null,
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.CodeAndMessageResponse.class);
    }

    public static class Playlist {
        public static final UrlMeta<PlaylistResponse> DETAIL = new UrlMeta<>(
                "/playlist/detail",
                Set.of("id"),
                Set.of("s"/*subscribers counts default:8*/),
                true,
                false,
                false,
                true,
                Set.of(200),
                PlaylistResponse.class);
        public static final UrlMeta<MusicApiService.CodeAndMessageResponse> MODIFY_TRACKS = new UrlMeta<>(
                "/playlist/tracks",
                Set.of("op"/*add|del*/, "pid"/*playlistId*/, "tracks"/*musicIds*/),
                null,
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.CodeAndMessageResponse.class);
        public static final UrlMeta<MusicApiService.CodeAndMessageResponse> MODIFY_SUBSCRIBE = new UrlMeta<>(
                "/playlist/subscribe",
                Set.of("t"/*operation type: 1(subscribe)|2(unsubscribe)*/, "id"/*playlistId*/),
                null,
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.CodeAndMessageResponse.class);
        public static final UrlMeta<MusicApiService.IntelligentListResponse> INTELLIGENT_LIST = new UrlMeta<>(
                "/playmode/intelligence/list",
                Set.of("id"/*musicId*/, "pid"/*playlistId*/),
                Set.of("sid"/*startId(track to start)*/),
                true,
                false,
                false,
                true,
                Set.of(200, 400/*Unsupported playlist, handle manually*/),
                MusicApiService.IntelligentListResponse.class);
    }

    public static class Music {
        public static final UrlMeta<MusicApiService.GetDirectResourceUrlResponse> URL = new UrlMeta<>(
                "/song/url/v1",
                Set.of("id", "unblock"/*true|false*/, "level"/* standard|higher|exhigh|lossless|hires|jyeffect|sky|dolby|vivid|jymaster */),
                null,
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.GetDirectResourceUrlResponse.class);
        public static final UrlMeta<MusicApiService.GetMatchResourceUrlResponse> UNBLOCK = new UrlMeta<>(
                "/song/url/match",
                Set.of("id"),
                Set.of("source"/*pyncmd|bodian|kuwo|kugou|qq|migu*/),
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.GetMatchResourceUrlResponse.class);
        public static final UrlMeta<MusicApiService.MusicDetailsResponse> DETAIL = new UrlMeta<>(
                "/song/detail",
                Set.of("ids"),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.MusicDetailsResponse.class);
        public static final UrlMeta<LyricInfo> WORD_BY_WORD_LYRIC = new UrlMeta<>(
                "/lyric/new",
                Set.of("id"),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                LyricInfo.class);
    }

    public static class Album {
        public static final UrlMeta<MusicApiService.GetAlbumDetailResult> DETAIL = new UrlMeta<>(
                "/album",
                Set.of("id"),
                null,
                true,
                false,
                false,
                true,
                Set.of(200),
                MusicApiService.GetAlbumDetailResult.class);
        public static final UrlMeta<MusicApiService.CodeAndMessageResponse> MODIFY_SUBSCRIBE = new UrlMeta<>(
                "/album/sub",
                Set.of("t"/*operation type: 1(subscribe)|2(unsubscribe)*/, "id"/*albumId*/),
                null,
                true,
                false,
                false,
                false,
                Set.of(200),
                MusicApiService.CodeAndMessageResponse.class);
    }

    public static class Search {
        public static final UrlMeta<String> CLOUD = new UrlMeta<>(
                "/cloudsearch",
                Set.of("keywords"),
                Set.of("limit"/*default:30*/,
                        "offset",
                        "type"
                        /* 1: song, 10: album, 100: artist, 1000: playlist, 1002: user, 1004: MV, 1006: lyric, 1009: radio, 1014: video, 1018: comprehensive, 2000: voice */),
                true,
                false,
                false,
                true,
                Set.of(200),
                String.class);
    }
}
