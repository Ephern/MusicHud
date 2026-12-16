package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.throwable.ApiException;
import indi.etern.musichud.throwable.ApiTransportException;
import indi.etern.musichud.utils.JsonUtil;
import indi.etern.musichud.utils.http.ApiClient;
import org.apache.logging.log4j.Logger;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Endpoint dispatch ported from api-enhanced module/*.js (one handler per route in ApiServerEndpointsMeta).
public final class NcmDispatcher {
    private static final Logger LOGGER = MusicHud.getLogger(NcmDispatcher.class);
    private static final String DOMAIN = "https://music.163.com";
    private static final String EAPI_DOMAIN = "https://interfacepc.music.163.com";
    private static final String XEAPI_DOMAIN = "https://interface3.music.163.com";
    private static final String UA_WEAPI_PC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 Edg/124.0.0.0";
    private static final String UA_API_IPHONE = "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)";
    private static final String UA_API_ANDROID = "NeteaseMusic/9.5.61.260802021928(9005061);Dalvik/2.1.0 (Linux; U; Android 12; HBN-AL00 Build/cd737a2.0)";
    private static final String UA_API_OSX = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String STATIC_CHECK_TOKEN = "9ca17ae2e6ffcda170e2e6ee8af14fbabdb988f225b3868eb2c15a879b9a83d274a790ac8ff54a97b889d5d42af0feaec3b92af58cff99c470a7eafd88f75e839a9ea7c14e909da883e83fb692a3abdb6b92adee9e";
    private static final Set<Integer> SPECIAL_STATUS_CODES = Set.of(201, 302, 400, 502, 800, 801, 802, 803);

    private enum CryptoKind {WEAPI, EAPI, XEAPI}

    private record Upstream(JsonObject body, List<String> cookies, int httpStatus) {
    }

    private NcmDispatcher() {
    }

    public static JsonObject dispatch(String url, JsonObject query, String userCookie) {
        return switch (url) {
            case "/register/anonimous" -> anonymousHandler();
            case "/login/cellphone" -> phoneLoginHandler(query, userCookie);
            case "/login/refresh" -> {
                Upstream result = call("/api/login/token/refresh", new JsonObject(), userCookie, CryptoKind.EAPI, false, null, true);
                yield withCookieIf200(result);
            }
            case "/login/qr/key" -> {
                JsonObject data = new JsonObject();
                data.addProperty("type", 3);
                Upstream result = call("/api/login/qrcode/unikey", data, userCookie, CryptoKind.EAPI, false, null, true);
                JsonObject body = new JsonObject();
                body.add("data", result.body());
                body.addProperty("code", 200);
                yield body;
            }
            case "/login/qr/create" -> qrCreateHandler(query);
            case "/login/qr/check" -> {
                JsonObject data = new JsonObject();
                addElem(data, "key", query.get("key"));
                data.addProperty("type", 3);
                Upstream result = call("/api/login/qrcode/client/login", data, userCookie, CryptoKind.EAPI, false, null, true);
                JsonObject body = result.body().deepCopy();
                body.addProperty("cookie", String.join(";", result.cookies()));
                yield body;
            }
            case "/captcha/sent" -> {
                JsonObject data = new JsonObject();
                addElem(data, "ctcode", orDefault(query, "ctcode", new JsonPrimitive("86")));
                data.addProperty("secrete", "music_middleuser_pclogin");
                addElem(data, "cellphone", query.get("phone"));
                yield call("/api/sms/captcha/sent", data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/user/account" -> call("/api/nuser/account/get", new JsonObject(), userCookie, CryptoKind.WEAPI, false, null, true).body();
            case "/vip/growthpoint" -> call("/api/vipnewcenter/app/level/growhpoint/basic", new JsonObject(), userCookie, CryptoKind.WEAPI, false, null, true).body();
            case "/user/playlist" -> {
                JsonObject data = new JsonObject();
                addElem(data, "uid", query.get("uid"));
                addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(30)));
                addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
                data.addProperty("includeVideo", true);
                yield normalizePlaylistList(call("/api/user/playlist", data, userCookie, CryptoKind.WEAPI,
                        false, null, true).body());
            }
            case "/user/playlist/create" -> userPlaylistListHandler(query, userCookie, "/api/user/playlist/create");
            case "/user/playlist/collect" -> userPlaylistListHandler(query, userCookie, "/api/user/playlist/collect");
            case "/user/dj" -> {
                JsonObject data = new JsonObject();
                addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(30)));
                addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
                yield call("/api/dj/program/" + scalarOf(query.get("uid")), data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/artist/sublist" -> sublistHandler(query, userCookie, "/api/artist/sublist");
            case "/album/sublist" -> sublistHandler(query, userCookie, "/api/album/sublist");
            case "/user/record" -> {
                JsonObject data = new JsonObject();
                addElem(data, "uid", query.get("uid"));
                addElem(data, "type", orDefault(query, "type", new JsonPrimitive(0)));
                yield call("/api/v1/play/record", data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/record/recent/song" -> recentHandler(query, userCookie, "/api/play-record/song/list");
            case "/record/recent/playlist" -> recentHandler(query, userCookie, "/api/play-record/playlist/list");
            case "/record/recent/album" -> recentHandler(query, userCookie, "/api/play-record/album/list");
            case "/scrobble/v1" -> Ncbl.scrobbleV1(query, userCookie);
            case "/user/cloud" -> {
                JsonObject data = new JsonObject();
                addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(30)));
                addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
                yield call("/api/v1/cloud/get", data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/user/cloud/del" -> {
                JsonObject data = new JsonObject();
                JsonArray songIds = new JsonArray();
                JsonElement id = query.get("id");
                songIds.add(id == null ? com.google.gson.JsonNull.INSTANCE : id.deepCopy());
                data.add("songIds", songIds);
                yield call("/api/cloud/del", data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/cloud/upload/token" -> cloudUploadTokenHandler(query, userCookie);
            case "/cloud/upload/complete" -> cloudUploadCompleteHandler(query, userCookie);
            case "/artist/detail" -> {
                JsonObject data = new JsonObject();
                addElem(data, "id", query.get("id"));
                yield call("/api/artist/head/info/get", data, userCookie, CryptoKind.EAPI, false, null, true).body();
            }
            case "/artist/songs" -> {
                JsonObject data = new JsonObject();
                addElem(data, "id", query.get("id"));
                data.addProperty("private_cloud", "true");
                data.addProperty("work_type", 1);
                addElem(data, "order", orDefault(query, "order", new JsonPrimitive("hot")));
                addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
                addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(100)));
                yield call("/api/v1/artist/songs", data, userCookie, CryptoKind.EAPI, false, null, true).body();
            }
            case "/artist/album" -> {
                JsonObject data = artistAlbumData(query);
                yield call("/api/artist/albums/" + scalarOf(query.get("id")), data, userCookie,
                        CryptoKind.WEAPI, false, null, true).body();
            }
            case "/artist/sub" -> {
                JsonObject data = new JsonObject();
                addElem(data, "artistId", query.get("id"));
                data.addProperty("artistIds", "[" + scalarOf(query.get("id")) + "]");
                yield call("/api/artist/" + (looseOne(query.get("t")) ? "sub" : "unsub"), data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/playlist/detail" -> {
                JsonObject data = new JsonObject();
                addElem(data, "id", query.get("id"));
                data.addProperty("n", 100000);
                addElem(data, "s", orDefault(query, "s", new JsonPrimitive(8)));
                yield call("/api/v6/playlist/detail", data, userCookie, CryptoKind.EAPI, false, null, true).body();
            }
            case "/playlist/tracks" -> playlistTracksHandler(query, userCookie);
            case "/playlist/subscribe" -> playlistSubscribeHandler(query, userCookie);
            case "/playmode/intelligence/list" ->
                    call("/api/playmode/intelligence/list", intelligentListData(query), userCookie,
                            CryptoKind.EAPI, false, null, true).body();
            case "/song/url/v1" -> songUrlV1Handler(query, userCookie);
            case "/song/url/match" -> songUrlMatchHandler(query);
            case "/song/detail" -> {
                JsonObject data = new JsonObject();
                data.addProperty("c", buildSongDetailC(query.get("ids")));
                yield call("/api/v3/song/detail", data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/lyric/new" -> {
                JsonObject data = new JsonObject();
                addElem(data, "id", query.get("id"));
                data.addProperty("cp", false);
                data.addProperty("tv", 0);
                data.addProperty("lv", 0);
                data.addProperty("rv", 0);
                data.addProperty("kv", 0);
                data.addProperty("yv", 0);
                data.addProperty("ytv", 0);
                data.addProperty("yrv", 0);
                yield call("/api/song/lyric/v1", data, userCookie, CryptoKind.EAPI, false, null, true).body();
            }
            case "/album" -> call("/api/v1/album/" + scalarOf(query.get("id")), new JsonObject(), userCookie, CryptoKind.WEAPI, false, null, true).body();
            case "/album/sub" -> {
                JsonObject data = new JsonObject();
                addElem(data, "id", query.get("id"));
                yield call("/api/album/" + (looseOne(query.get("t")) ? "sub" : "unsub"), data, userCookie, CryptoKind.WEAPI, false, null, true).body();
            }
            case "/cloudsearch" -> {
                JsonObject data = new JsonObject();
                addElem(data, "s", query.get("keywords"));
                addElem(data, "type", orDefault(query, "type", new JsonPrimitive(1)));
                addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(30)));
                addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
                data.addProperty("total", true);
                yield call("/api/cloudsearch/pc", data, userCookie, CryptoKind.EAPI, false, null, true).body();
            }
            default -> throw new IllegalStateException("No direct NCM handler for endpoint: " + url);
        };
    }

    private static JsonObject withCookieIf200(Upstream result) {
        JsonObject body = result.body().deepCopy();
        if (codeOf(body) == 200) {
            body.addProperty("cookie", String.join(";", result.cookies()));
        }
        return body;
    }

    private static JsonObject anonymousHandler() {
        Upstream result = registerAnonymous();
        String token = NcmCookies.extractCookieValue(result.cookies(), "MUSIC_A");
        if (token != null) {
            NcmSession.anonymousToken = token;
        }
        return withCookieIf200(result);
    }

    private static JsonObject phoneLoginHandler(JsonObject query, String userCookie) {
        JsonObject data = new JsonObject();
        data.addProperty("type", "1");
        data.addProperty("https", "true");
        addElem(data, "phone", query.get("phone"));
        addElem(data, "countrycode", orDefault(query, "countrycode", new JsonPrimitive("86")));
        JsonElement captcha = query.get("captcha");
        if (truthy(captcha)) {
            addElem(data, "captcha", captcha);
        } else {
            JsonElement md5Password = query.get("md5_password");
            if (truthy(md5Password)) {
                addElem(data, "password", md5Password);
            } else if (query.has("password")) {
                data.addProperty("password", NcmCrypto.md5Hex(scalarOf(query.get("password"))));
            }
        }
        data.addProperty("remember", "true");
        JsonElement sca = query.get("sca");
        data.addProperty("secureCaptcha", truthy(sca) ? scalarOf(sca) : "");
        Upstream result = call("/api/w/login/cellphone", data, userCookie, CryptoKind.WEAPI, false, null, true);
        JsonObject body = result.body().deepCopy();
        if (codeOf(body) == 200) {
            String renamed = JsonUtil.gson.toJson(body).replace("avatarImgId_str", "avatarImgIdStr");
            body = JsonParser.parseString(renamed).getAsJsonObject();
            body.addProperty("cookie", String.join(";", result.cookies()));
        }
        return body;
    }

    private static JsonObject qrCreateHandler(JsonObject query) {
        String key = scalarOf(query.get("key"));
        String url = "https://music.163.com/login?codekey=" + key;
        JsonObject body = new JsonObject();
        body.addProperty("code", 200);
        JsonObject data = new JsonObject();
        data.addProperty("qrurl", url);
        data.addProperty("qrimg", truthy(query.get("qrimg")) ? NcmQr.toDataUrl(url) : "");
        body.add("data", data);
        return body;
    }

    private static JsonObject userPlaylistListHandler(JsonObject query, String userCookie, String uri) {
        JsonObject data = new JsonObject();
        addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive("100")));
        addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive("0")));
        addElem(data, "userId", query.get("uid"));
        data.addProperty("isWebview", "true");
        data.addProperty("includeRedHeart", "true");
        data.addProperty("includeTop", "true");
        return call(uri, data, userCookie, CryptoKind.EAPI, false, null, true).body();
    }

    private static JsonObject sublistHandler(JsonObject query, String userCookie, String uri) {
        JsonObject data = new JsonObject();
        addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(25)));
        addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
        data.addProperty("total", true);
        return call(uri, data, userCookie, CryptoKind.WEAPI, false, null, true).body();
    }

    private static JsonObject recentHandler(JsonObject query, String userCookie, String uri) {
        JsonObject data = new JsonObject();
        addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(100)));
        return call(uri, data, userCookie, CryptoKind.WEAPI, false, null, true).body();
    }

    private static JsonObject playlistTracksHandler(JsonObject query, String userCookie) {
        String tracksRaw = scalarOf(query.get("tracks"));
        List<String> tracks = tracksRaw == null ? List.of() : List.of(tracksRaw.split(","));
        Upstream first = call("/api/playlist/manipulate/tracks", tracksData(query, tracks), userCookie, CryptoKind.EAPI, false, null, true);
        int code = codeOf(first.body());
        if (code == 512) {
            List<String> doubled = new ArrayList<>(tracks);
            doubled.addAll(tracks);
            return call("/api/playlist/manipulate/tracks", tracksData(query, doubled), userCookie, CryptoKind.EAPI, false, null, true).body();
        }
        int status = first.body().has("code") && !first.body().get("code").isJsonNull() ? code : first.httpStatus();
        if (SPECIAL_STATUS_CODES.contains(status)) {
            status = 200;
        }
        JsonObject body = new JsonObject();
        body.addProperty("status", 200);
        body.add("body", first.body().deepCopy());
        if (status != 200) {
            return body;
        }
        JsonArray cookies = new JsonArray();
        for (String cookie : first.cookies()) {
            cookies.add(cookie);
        }
        body.add("cookie", cookies);
        return body;
    }

    static JsonObject artistAlbumData(JsonObject query) {
        JsonObject data = new JsonObject();
        addElem(data, "limit", orDefault(query, "limit", new JsonPrimitive(30)));
        addElem(data, "offset", orDefault(query, "offset", new JsonPrimitive(0)));
        data.addProperty("total", true);
        return data;
    }

    static JsonObject intelligentListData(JsonObject query) {
        JsonObject data = new JsonObject();
        addElem(data, "songId", query.get("id"));
        data.addProperty("type", "fromPlayOne");
        addElem(data, "playlistId", query.get("pid"));
        JsonElement sid = query.get("sid");
        addElem(data, "startMusicId", truthy(sid) ? sid : query.get("id"));
        addElem(data, "count", orDefault(query, "count", new JsonPrimitive(1)));
        return data;
    }

    private static JsonObject tracksData(JsonObject query, List<String> tracks) {
        JsonObject data = new JsonObject();
        addElem(data, "op", query.get("op"));
        addElem(data, "pid", query.get("pid"));
        JsonArray array = new JsonArray();
        for (String track : tracks) {
            array.add(track);
        }
        data.addProperty("trackIds", JsonUtil.gson.toJson(array));
        data.addProperty("imme", "true");
        return data;
    }

    private static JsonObject playlistSubscribeHandler(JsonObject query, String userCookie) {
        JsonObject data = new JsonObject();
        addElem(data, "id", query.get("id"));
        JsonElement t = query.get("t");
        boolean strictOne = t != null && t.isJsonPrimitive() && t.getAsJsonPrimitive().isNumber() && t.getAsLong() == 1;
        if (strictOne) {
            data.addProperty("checkToken", STATIC_CHECK_TOKEN);
        }
        String path = looseOne(t) ? "subscribe" : "unsubscribe";
        return call("/api/playlist/" + path, data, userCookie, CryptoKind.EAPI, true, null, true).body();
    }

    private static JsonObject songUrlV1Handler(JsonObject query, String userCookie) {
        String id = scalarOf(query.get("id"));
        JsonElement unblock = query.get("unblock");
        boolean unblockRequested = unblock != null && unblock.isJsonPrimitive()
                && ((unblock.getAsJsonPrimitive().isBoolean() && unblock.getAsBoolean())
                || (unblock.getAsJsonPrimitive().isString() && "true".equals(unblock.getAsString())));
        String level = scalarOf(query.get("level"));
        if (unblockRequested) {
            try {
                String source = scalarOf(query.get("source"));
                String url = NcmMatcher.matchID(id, source, true);
                if (url != null) {
                    JsonObject body = new JsonObject();
                    body.addProperty("code", 200);
                    body.addProperty("msg", "Warning: Customizing unblock sources is not supported on this endpoint. Please use `/song/url/match` instead.");
                    JsonArray arr = new JsonArray();
                    JsonObject item = new JsonObject();
                    item.addProperty("id", parseLongOr(id, 0));
                    item.addProperty("url", url);
                    item.addProperty("type", "flac");
                    item.addProperty("level", level);
                    item.addProperty("freeTrialInfo", "null");
                    item.addProperty("fee", 0);
                    item.addProperty("proxyUrl", url.contains("kuwo") ? url : "");
                    arr.add(item);
                    body.add("data", arr);
                    return body;
                }
            } catch (Exception e) {
                LOGGER.debug("song_url_v1 unblock failed for {}, falling back to official: {}", id, e.getMessage());
            }
        }
        JsonObject data = new JsonObject();
        data.addProperty("ids", "[" + id + "]");
        addElem(data, "level", query.get("level"));
        data.addProperty("encodeType", "flac");
        Map<String, String> cookieOverrides = null;
        if ("sky".equals(level)) {
            addElem(data, "immerseType", orDefault(query, "immerseType", new JsonPrimitive("c51")));
        }
        if ("vivid".equals(level)) {
            data.addProperty("encodeType", "mp3");
            cookieOverrides = Map.of("os", "android", "appver", "9.5.61");
        }
        return call("/api/song/enhance/player/url/v1", data, userCookie, CryptoKind.XEAPI,
                false, cookieOverrides, true).body().deepCopy();
    }

    private static JsonObject songUrlMatchHandler(JsonObject query) {
        String id = scalarOf(query.get("id"));
        String source = scalarOf(query.get("source"));
        try {
            String url = NcmMatcher.matchID(id, source, true);
            if (url == null) {
                throw new IllegalStateException("No available source found");
            }
            JsonObject body = new JsonObject();
            body.addProperty("code", 200);
            body.addProperty("data", url);
            body.addProperty("proxyUrl", url.contains("kuwo") ? url : "");
            return body;
        } catch (Exception e) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 500);
            body.addProperty("msg", e.getMessage() == null ? "unblock error" : e.getMessage());
            body.add("data", new JsonArray());
            return body;
        }
    }

    private static JsonObject cloudUploadTokenHandler(JsonObject query, String userCookie) {
        String md5 = scalarOf(query.get("md5"));
        JsonElement fileSize = query.get("fileSize");
        String filename = scalarOf(query.get("filename"));
        if (md5 == null || fileSize == null || filename == null) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 400);
            body.addProperty("msg", "缺少必要参数: md5, fileSize, filename");
            return body;
        }
        String ext = filename.contains(".") ? filename.substring(filename.lastIndexOf('.') + 1) : "mp3";
        JsonObject checkData = new JsonObject();
        checkData.addProperty("bitrate", "999000");
        checkData.addProperty("ext", "");
        addElem(checkData, "length", fileSize);
        checkData.addProperty("md5", md5);
        checkData.addProperty("songId", "0");
        checkData.addProperty("version", 1);
        Upstream checkRes = call("/api/cloud/upload/check", checkData, userCookie, CryptoKind.EAPI, false, null, true);
        String bucket = "jd-musicrep-privatecloud-audio-public";
        JsonObject tokenData = new JsonObject();
        tokenData.addProperty("bucket", bucket);
        tokenData.addProperty("ext", ext);
        String stripped = filename.replaceFirst("\\.[^.]+$", "").replaceAll("\\s", "").replace(".", "_");
        tokenData.addProperty("filename", stripped);
        tokenData.addProperty("local", false);
        tokenData.addProperty("nos_product", 3);
        tokenData.addProperty("type", "audio");
        tokenData.addProperty("md5", md5);
        Upstream tokenRes = call("/api/nos/token/alloc", tokenData, userCookie, CryptoKind.WEAPI, false, null, true);
        JsonObject tokenBody = tokenRes.body();
        JsonObject resultNode = tokenBody.has("result") && tokenBody.get("result").isJsonObject()
                ? tokenBody.getAsJsonObject("result") : null;
        if (resultNode == null || !resultNode.has("objectKey") || resultNode.get("objectKey").isJsonNull()) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 500);
            body.addProperty("msg", "获取上传token失败");
            body.add("detail", tokenBody.deepCopy());
            return body;
        }
        JsonObject lbs;
        try {
            lbs = getJson("https://wanproxy.127.net/lbs?version=1.0&bucketname=" + bucket);
        } catch (Exception e) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 500);
            body.addProperty("msg", "获取上传服务器地址失败");
            body.addProperty("detail", e.getMessage());
            return body;
        }
        if (lbs == null || !lbs.has("upload") || !lbs.get("upload").isJsonArray() || lbs.getAsJsonArray("upload").isEmpty()) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 500);
            body.addProperty("msg", "获取上传服务器地址无效");
            if (lbs != null) {
                body.add("detail", lbs.deepCopy());
            }
            return body;
        }
        String uploadHost = lbs.getAsJsonArray("upload").get(0).getAsString();
        String objectKey = resultNode.get("objectKey").getAsString();
        JsonObject data = new JsonObject();
        addIfPresent(data, "needUpload", checkRes.body());
        addIfPresent(data, "songId", checkRes.body());
        if (resultNode.has("token")) {
            data.add("uploadToken", resultNode.get("token").deepCopy());
        }
        data.addProperty("objectKey", objectKey);
        if (resultNode.has("resourceId")) {
            data.add("resourceId", resultNode.get("resourceId").deepCopy());
        }
        data.addProperty("uploadUrl", uploadHost + "/" + bucket + "/" + objectKey.replace("/", "%2F") + "?offset=0&complete=true&version=1.0");
        data.addProperty("bucket", bucket);
        data.addProperty("md5", md5);
        data.add("fileSize", fileSize.deepCopy());
        data.addProperty("filename", filename);
        JsonObject body = new JsonObject();
        body.addProperty("code", 200);
        body.add("data", data);
        return body;
    }

    private static JsonObject cloudUploadCompleteHandler(JsonObject query, String userCookie) {
        String songId = scalarOf(query.get("songId"));
        String resourceId = scalarOf(query.get("resourceId"));
        String md5 = scalarOf(query.get("md5"));
        String filename = scalarOf(query.get("filename"));
        if (songId == null || resourceId == null || md5 == null || filename == null) {
            JsonObject body = new JsonObject();
            body.addProperty("code", 400);
            body.addProperty("msg", "缺少必要参数: songId, resourceId, md5, filename");
            return body;
        }
        String songName = scalarOf(query.get("song"));
        if (songName == null || songName.isEmpty()) {
            songName = filename.contains(".") ? filename.substring(0, filename.lastIndexOf('.')) : filename;
        }
        JsonObject infoData = new JsonObject();
        infoData.addProperty("md5", md5);
        infoData.addProperty("songid", songId);
        infoData.addProperty("filename", filename);
        infoData.addProperty("song", songName);
        JsonElement album = query.get("album");
        infoData.addProperty("album", truthy(album) ? scalarOf(album) : "未知专辑");
        JsonElement artist = query.get("artist");
        infoData.addProperty("artist", truthy(artist) ? scalarOf(artist) : "未知艺术家");
        infoData.addProperty("bitrate", "999000");
        infoData.addProperty("resourceId", resourceId);
        Upstream res2 = call("/api/upload/cloud/info/v2", infoData, userCookie, CryptoKind.EAPI, false, null, true);
        if (codeOf(res2.body()) != 200) {
            JsonObject body = new JsonObject();
            body.addProperty("code", codeOf(res2.body()) != 0 ? codeOf(res2.body()) : 500);
            body.addProperty("msg", res2.body().has("msg") && !res2.body().get("msg").isJsonNull()
                    ? res2.body().get("msg").getAsString() : "上传云盘信息失败");
            body.add("detail", res2.body().deepCopy());
            return body;
        }
        JsonObject pubData = new JsonObject();
        JsonElement newSongId = res2.body().get("songId");
        if (newSongId != null) {
            pubData.add("songid", newSongId.deepCopy());
        }
        Upstream res3 = call("/api/cloud/pub/v2", pubData, userCookie, CryptoKind.EAPI, false, null, true);
        JsonObject data = new JsonObject();
        if (newSongId != null) {
            data.add("songId", newSongId.deepCopy());
        }
        for (Map.Entry<String, JsonElement> entry : res3.body().entrySet()) {
            data.add(entry.getKey(), entry.getValue().deepCopy());
        }
        JsonObject body = new JsonObject();
        body.addProperty("code", 200);
        body.add("data", data);
        return body;
    }

    private static String buildSongDetailC(JsonElement ids) {
        List<String> list = new ArrayList<>();
        if (ids != null && ids.isJsonPrimitive() && ids.getAsJsonPrimitive().isString()) {
            for (String part : ids.getAsString().split("\\s*,\\s*")) {
                if (!part.isEmpty()) {
                    list.add(part);
                }
            }
        } else if (ids != null && ids.isJsonArray()) {
            for (JsonElement element : ids.getAsJsonArray()) {
                list.add(scalarOf(element));
            }
        }
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append("{\"id\":").append(list.get(i)).append('}');
        }
        return builder.append(']').toString();
    }

    private static Upstream registerAnonymous() {
        String deviceId = NcmSession.generateDeviceId();
        String xorKey = "3go8&$8*3*3h0k(2)2";
        StringBuilder xored = new StringBuilder(deviceId.length());
        for (int i = 0; i < deviceId.length(); i++) {
            xored.append((char) (deviceId.charAt(i) ^ xorKey.charAt(i % xorKey.length())));
        }
        String digest = NcmCrypto.md5Hex(xored.toString());
        String encodedId = java.util.Base64.getEncoder().encodeToString(
                (deviceId + " " + java.util.Base64.getEncoder().encodeToString(
                        NcmCrypto.hexToBytes(digest))).getBytes(StandardCharsets.UTF_8));
        JsonObject data = new JsonObject();
        data.addProperty("username", encodedId);
        return call("/api/register/anonimous", data, null, CryptoKind.XEAPI, false, null, false);
    }

    private static void ensureAnonymousToken() {
        if (NcmSession.anonymousToken != null) {
            return;
        }
        synchronized (NcmSession.anonymousLock) {
            if (NcmSession.anonymousToken != null) {
                return;
            }
            try {
                Upstream result = registerAnonymous();
                String token = NcmCookies.extractCookieValue(result.cookies(), "MUSIC_A");
                if (token != null) {
                    NcmSession.anonymousToken = token;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to bootstrap anonymous token", e);
            }
        }
    }

    private static void ensureXeapiKey() {
        if (NcmSession.xeapiKeyState != null) {
            return;
        }
        synchronized (NcmSession.xeapiKeyLock) {
            if (NcmSession.xeapiKeyState != null) {
                return;
            }
            NcmSession.xeapiKeyState = NcmCrypto.fetchXeapiKeyState(ApiClient.CLIENT, NcmSession.ensureDeviceId(), "");
        }
    }

    private static Upstream call(String uri, JsonObject data, String userCookie, CryptoKind crypto,
                                 boolean checkTokenV2, Map<String, String> cookieOverrides, boolean ensureToken) {
        if (ensureToken) {
            ensureAnonymousToken();
        }
        data.addProperty("e_r", false);
        LinkedHashMap<String, String> userCookieMap = NcmCookies.parseCookie(userCookie == null ? "" : userCookie);
        if (cookieOverrides != null) {
            userCookieMap.putAll(cookieOverrides);
        }
        boolean probeNmtid = NcmSession.capturedNmtid == null && NcmSession.nmtidRetriesLeft.get() > 0;
        NcmCookies.ProcessContext context = new NcmCookies.ProcessContext(
                NcmSession.deviceId, NcmSession.anonymousToken, NcmSession.capturedNmtid, probeNmtid);
        LinkedHashMap<String, String> processed = NcmCookies.processCookie(userCookieMap, crypto.name().toLowerCase(), context);

        LinkedHashMap<String, String> form = new LinkedHashMap<>();
        String url;
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/x-www-form-urlencoded;charset=utf-8");
        switch (crypto) {
            case WEAPI -> {
                builder.header("Referer", DOMAIN);
                builder.header("User-Agent", UA_WEAPI_PC);
                data.addProperty("csrf_token", processed.getOrDefault("__csrf", ""));
                if (checkTokenV2) {
                    builder.header("X-antiCheatToken", "");
                }
                builder.header("Cookie", NcmCookies.cookieObjToString(processed));
                NcmCrypto.WeapiResult encrypted = NcmCrypto.weapi(data);
                form.put("params", encrypted.params());
                form.put("encSecKey", encrypted.encSecKey());
                url = DOMAIN + "/weapi/" + uri.substring(5);
            }
            case EAPI -> {
                LinkedHashMap<String, String> header = NcmCookies.buildEapiHeader(processed, generateRequestId(),
                        checkTokenV2 ? "" : null);
                JsonObject headerJson = new JsonObject();
                for (Map.Entry<String, String> entry : header.entrySet()) {
                    headerJson.addProperty(entry.getKey(), entry.getValue());
                }
                data.add("header", headerJson);
                builder.header("Cookie", NcmCookies.createHeaderCookie(header));
                builder.header("User-Agent", "osx".equals(processed.get("os")) ? UA_API_OSX : UA_API_IPHONE);
                form.put("params", NcmCrypto.eapiParams(uri, data));
                url = EAPI_DOMAIN + "/eapi/" + uri.substring(5);
            }
            case XEAPI -> {
                ensureXeapiKey();
                NcmCrypto.XeapiKeyState state = NcmSession.xeapiKeyState;
                boolean androidCookie = "android".equals(processed.get("os"));
                String xeapiAppver = androidCookie && processed.get("appver") != null && !processed.get("appver").isEmpty()
                        ? processed.get("appver") : "9.1.65";
                String xeapiOsver = androidCookie && processed.get("osver") != null && !processed.get("osver").isEmpty()
                        ? processed.get("osver") : "16";
                String buildver = processed.get("buildver") != null && !processed.get("buildver").isEmpty()
                        ? processed.get("buildver") : String.valueOf(System.currentTimeMillis() / 1000);
                String deviceId = processed.getOrDefault("deviceId", "");
                String sDeviceId = processed.get("sDeviceId") != null && !processed.get("sDeviceId").isEmpty()
                        ? processed.get("sDeviceId") : deviceId;
                builder.header("User-Agent", UA_API_ANDROID);
                builder.header("X-Client-Enc-State", "ENCRYPTED");
                builder.header("x-aeapi", "true");
                builder.header("x-deviceid", deviceId);
                builder.header("x-os", "android");
                builder.header("x-osver", xeapiOsver);
                builder.header("x-appver", xeapiAppver);
                builder.header("x-sdeviceid", sDeviceId);
                builder.header("x-buildver", buildver);
                if (processed.get("MUSIC_U") != null && !processed.get("MUSIC_U").isEmpty()) {
                    builder.header("x-music-u", processed.get("MUSIC_U"));
                }
                if (checkTokenV2) {
                    builder.header("X-antiCheatToken", "");
                }
                LinkedHashMap<String, String> xeapiCookie = new LinkedHashMap<>(processed);
                xeapiCookie.put("os", "android");
                xeapiCookie.put("osver", xeapiOsver);
                xeapiCookie.put("appver", xeapiAppver);
                xeapiCookie.put("buildver", buildver);
                xeapiCookie.put("deviceId", deviceId);
                xeapiCookie.put("sDeviceId", sDeviceId);
                builder.header("Cookie", NcmCookies.cookieObjToString(xeapiCookie));
                LinkedHashMap<String, String> formData = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> entry : data.entrySet()) {
                    if ("e_r".equals(entry.getKey())) {
                        continue;
                    }
                    formData.put(entry.getKey(), scalarStringOf(entry.getValue()));
                }
                NcmCrypto.XeapiParams params = NcmCrypto.xeapi(formData, state,
                        NcmSession.xeapiSessionKey, NcmSession.xeapiSessionId, "android");
                form.put("C", params.c());
                form.put("S", params.s());
                form.put("R", params.r());
                url = XEAPI_DOMAIN + "/xeapi/" + uri.substring(5);
            }
            default -> throw new IllegalStateException("unknown crypto " + crypto);
        }
        String ip = NcmSession.cnIp();
        builder.header("X-Real-IP", ip);
        builder.header("X-Forwarded-For", ip);
        builder.uri(URI.create(url));
        builder.POST(HttpRequest.BodyPublishers.ofString(NcmCookies.formBody(form), StandardCharsets.UTF_8));
        LOGGER.debug("[{}] {}", crypto, uri);
        HttpResponse<byte[]> response;
        try {
            response = ApiClient.CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiTransportException(e);
        } catch (Exception e) {
            throw new ApiTransportException(e);
        }
        List<String> cookies = new ArrayList<>();
        for (String raw : response.headers().allValues("Set-Cookie")) {
            cookies.add(NcmCookies.cleanSetCookie(raw));
        }
        if (crypto == CryptoKind.EAPI && NcmSession.capturedNmtid == null
                && NcmSession.nmtidRetriesLeft.get() > 0 && userCookieMap.get("NMTID") == null) {
            if (NcmSession.nmtidRetriesLeft.decrementAndGet() >= 0) {
                String nmtid = NcmCookies.extractCookieValue(cookies, "NMTID");
                if (nmtid != null) {
                    NcmSession.capturedNmtid = nmtid;
                }
            }
        }
        if (crypto == CryptoKind.XEAPI) {
            response.headers().firstValue("x-encr-ssid").ifPresent(value -> NcmSession.xeapiSessionId = value);
            response.headers().firstValue("x-encr-sskey").ifPresent(value ->
                    NcmSession.xeapiSessionKey = value.getBytes(StandardCharsets.UTF_8));
        }
        JsonObject body;
        if (crypto == CryptoKind.XEAPI) {
            try {
                body = NcmCrypto.xeapiResDecrypt(response.body());
            } catch (Exception e) {
                throw new ApiException("xeapi response decrypt failed", e);
            }
        } else {
            String text = new String(response.body(), StandardCharsets.UTF_8);
            try {
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) {
                    throw new JsonSyntaxException("Upstream response is not a JSON object");
                }
                body = parsed.getAsJsonObject();
            } catch (JsonSyntaxException parseError) {
                if (crypto == CryptoKind.EAPI) {
                    try {
                        String plain = NcmCrypto.eapiResDecryptToString(text);
                        body = JsonParser.parseString(plain).getAsJsonObject();
                    } catch (Exception decryptError) {
                        throw parseError;
                    }
                } else {
                    throw parseError;
                }
            }
        }
        return new Upstream(body, cookies, response.statusCode());
    }

    private static JsonObject getJson(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = ApiClient.CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static String generateRequestId() {
        return System.currentTimeMillis() + "_" + String.format("%04d", NcmSession.randomInt(1000));
    }

    public static int codeOf(JsonObject body) {
        JsonElement code = body.get("code");
        if (code == null || code.isJsonNull() || !code.isJsonPrimitive()) {
            return 0;
        }
        try {
            return code.getAsInt();
        } catch (Exception e) {
            try {
                return Integer.parseInt(code.getAsString().trim());
            } catch (Exception ignored) {
                return 0;
            }
        }
    }

    private static void addElem(JsonObject target, String name, JsonElement element) {
        if (element != null) {
            target.add(name, element.deepCopy());
        }
    }

    private static void addIfPresent(JsonObject target, String name, JsonObject source) {
        JsonElement element = source.get(name);
        if (element != null && !element.isJsonNull()) {
            target.add(name, element.deepCopy());
        }
    }

    private static JsonObject normalizePlaylistList(JsonObject body) {
        if (body.has("data")) {
            return body;
        }
        JsonObject data = new JsonObject();
        addIfPresent(data, "subCount", body);
        addIfPresent(data, "playlist", body);
        addIfPresent(data, "more", body);
        addIfPresent(data, "count", body);
        JsonObject out = new JsonObject();
        out.addProperty("code", codeOf(body));
        out.add("data", data);
        return out;
    }

    private static JsonElement orDefault(JsonObject query, String name, JsonPrimitive fallback) {
        JsonElement element = query.get(name);
        return truthy(element) ? element : fallback;
    }

    static boolean truthy(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            if (primitive.isNumber()) {
                return primitive.getAsDouble() != 0;
            }
            if (primitive.isString()) {
                return !primitive.getAsString().isEmpty();
            }
        }
        return true;
    }

    private static boolean looseOne(JsonElement element) {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            return primitive.getAsLong() == 1;
        }
        if (primitive.isString()) {
            return "1".equals(primitive.getAsString().trim());
        }
        return false;
    }

    private static String scalarOf(JsonElement element) {
        return element == null || element.isJsonNull() ? null : scalarStringOf(element);
    }

    private static String scalarStringOf(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isString()) {
                return primitive.getAsString();
            }
            if (primitive.isNumber()) {
                return primitive.getAsString();
            }
            if (primitive.isBoolean()) {
                return String.valueOf(primitive.getAsBoolean());
            }
        }
        return JsonUtil.gson.toJson(element);
    }

    private static long parseLongOr(String text, long fallback) {
        try {
            return text == null ? fallback : Long.parseLong(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
