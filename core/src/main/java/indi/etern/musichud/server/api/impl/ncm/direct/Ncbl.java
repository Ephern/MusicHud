package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.utils.JsonUtil;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

// NCBL scrobble (PLV/PLD clientlog upload) ported from api-enhanced util/ncbl.js + module/scrobble_v1.js.
public final class Ncbl {
    private static final Logger LOGGER = MusicHud.getLogger(Ncbl.class);
    private static final int[] SIGMA = {0x61707865, 0x3320646e, 0x79622d32, 0x6b206574};
    private static final BigInteger RSA_N = new BigInteger("fd90bd466ff9bc8a3fec2fbcf263b90d5c564879fa5d7aab89b31c1d5cb4139d", 16);
    private static final int HEADER_FIXED_LEN = 70;
    private static final int DEFAULT_MAX_FRAME = 0x8000;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .executor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor())
            .build();

    public record AppCtx(String id, String nsm, String cid, String channel, String version, String versionCode,
                         String buildCode) {
    }

    public record DeviceCtx(String id, String ti, String sign, String model, String nnid, String nuid,
                            String csrf, String systemType, String systemVersion) {
    }

    public record AuthCtx(String id, String token, String sessionId, String vipType) {
    }

    public record Ctx(AppCtx app, DeviceCtx device, AuthCtx auth, long startTime, int processId) {
    }

    public record UploadResult(boolean success, String fileName, long payloadSize, JsonObject respBody) {
    }

    private Ncbl() {
    }

    public static byte[] chacha20(byte[] key, int counter, byte[] nonce, byte[] data) {
        byte[] out = new byte[data.length];
        for (int offset = 0; offset < data.length; offset += 64) {
            byte[] keyStream = chachaBlock(key, (counter + (offset >>> 6)), nonce);
            int end = Math.min(offset + 64, data.length);
            for (int i = offset; i < end; i++) {
                out[i] = (byte) (data[i] ^ keyStream[i - offset]);
            }
        }
        return out;
    }

    private static byte[] chachaBlock(byte[] key, int counter, byte[] nonce) {
        int[] state = new int[16];
        System.arraycopy(SIGMA, 0, state, 0, 4);
        for (int i = 0; i < 8; i++) {
            state[4 + i] = readUInt32LE(key, i * 4);
        }
        state[12] = counter;
        state[13] = readUInt32LE(nonce, 0);
        state[14] = readUInt32LE(nonce, 4);
        state[15] = readUInt32LE(nonce, 8);
        int[] work = state.clone();
        for (int i = 0; i < 10; i++) {
            quarterRound(work, 0, 4, 8, 12);
            quarterRound(work, 1, 5, 9, 13);
            quarterRound(work, 2, 6, 10, 14);
            quarterRound(work, 3, 7, 11, 15);
            quarterRound(work, 0, 5, 10, 15);
            quarterRound(work, 1, 6, 11, 12);
            quarterRound(work, 2, 7, 8, 13);
            quarterRound(work, 3, 4, 9, 14);
        }
        byte[] out = new byte[64];
        for (int i = 0; i < 16; i++) {
            writeUInt32LE(out, i * 4, work[i] + state[i]);
        }
        return out;
    }

    private static void quarterRound(int[] s, int a, int b, int c, int d) {
        s[a] += s[b];
        s[d] ^= s[a];
        s[d] = Integer.rotateLeft(s[d], 16);
        s[c] += s[d];
        s[b] ^= s[c];
        s[b] = Integer.rotateLeft(s[b], 12);
        s[a] += s[b];
        s[d] ^= s[a];
        s[d] = Integer.rotateLeft(s[d], 8);
        s[c] += s[d];
        s[b] ^= s[c];
        s[b] = Integer.rotateLeft(s[b], 7);
    }

    public static byte[] rsaWrap(byte[] keyA) {
        BigInteger wrapped = new BigInteger(1, keyA).modPow(BigInteger.valueOf(65537), RSA_N);
        byte[] raw = wrapped.toByteArray();
        byte[] out = new byte[32];
        int srcPos = Math.max(0, raw.length - 32);
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, srcPos, out, 32 - length, length);
        return out;
    }

    static byte[] gzip(byte[] data) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
            gzip.write(data);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return buffer.toByteArray();
    }

    public static byte[] encryptNCBL(byte[] meta, byte[] body) {
        byte[] keyA = NcmSession.randomBytes(32);
        byte[] uuid = NcmSession.randomBytes(16);
        uuid[6] = (byte) ((uuid[6] & 0x0F) | 0x40);
        uuid[8] = (byte) ((uuid[8] & 0x3F) | 0x80);
        int baseSeq = readUInt16LE(NcmSession.randomBytes(2), 0);
        return encryptNCBL(meta, body, keyA, uuid, baseSeq);
    }

    static byte[] encryptNCBL(byte[] metaBuf, byte[] bodyBuf, byte[] keyA, byte[] uuid, int baseSeq) {
        if ((keyA[0] & 0xFF) >= 0xA3) {
            keyA[0] = (byte) 0xA2;
        }
        byte[] keyB = rsaWrap(keyA);
        byte[] nonce = new byte[12];
        System.arraycopy(uuid, 0, nonce, 0, 12);
        int counter = readUInt32LE(uuid, 12) >>> 2;
        byte[] metaCipher = chacha20(keyB, counter, nonce, metaBuf);
        ByteArrayOutputStream metaBlock = new ByteArrayOutputStream();
        writeUInt16LE(metaBlock, 0x4343);
        writeUInt16LE(metaBlock, metaCipher.length);
        metaBlock.write(metaCipher, 0, metaCipher.length);
        byte[] metaBlockBytes = metaBlock.toByteArray();
        int headerLen = HEADER_FIXED_LEN + metaBlockBytes.length;
        byte[] compressed = gzip(bodyBuf);
        ByteArrayOutputStream trailing = new ByteArrayOutputStream();
        int seq = baseSeq;
        if (compressed.length == 0) {
            byte[] cipher = chacha20(keyA, counter, nonce, new byte[0]);
            writeUInt16LE(trailing, cipher.length);
            writeUInt32LE(trailing, seq);
            seq++;
        } else {
            for (int offset = 0; offset < compressed.length; offset += DEFAULT_MAX_FRAME) {
                int length = Math.min(DEFAULT_MAX_FRAME, compressed.length - offset);
                byte[] slice = new byte[length];
                System.arraycopy(compressed, offset, slice, 0, length);
                byte[] cipher = chacha20(keyA, counter, nonce, slice);
                writeUInt16LE(trailing, cipher.length);
                writeUInt32LE(trailing, seq);
                trailing.write(cipher, 0, cipher.length);
                seq++;
            }
        }
        byte[] trailingBytes = trailing.toByteArray();
        int frameCount = seq - baseSeq;
        byte[] header = new byte[HEADER_FIXED_LEN];
        System.arraycopy("NCBL".getBytes(StandardCharsets.US_ASCII), 0, header, 0, 4);
        writeUInt32LE(header, 4, 3);
        writeUInt16LE(header, 8, headerLen);
        System.arraycopy(uuid, 0, header, 10, 16);
        System.arraycopy(keyB, 0, header, 26, 32);
        writeUInt32LE(header, 58, baseSeq);
        writeUInt32LE(header, 62, baseSeq + frameCount - 1);
        writeUInt32LE(header, 66, trailingBytes.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header, 0, header.length);
        out.write(metaBlockBytes, 0, metaBlockBytes.length);
        out.write(trailingBytes, 0, trailingBytes.length);
        return out.toByteArray();
    }

    public static Ctx extractContext(Map<String, String> cookie) {
        String cid = cookie.get("WNMCID");
        if (cid == null || cid.isEmpty()) {
            cid = NcmSession.randomHex(3) + "." + System.currentTimeMillis() + ".01.0";
        }
        AppCtx app = new AppCtx(
                valueOr(cookie.get("appid"), ""),
                valueOr(cookie.get("WEVNSM"), "1.0.0"),
                cid,
                valueOr(cookie.get("channel"), "netease"),
                valueOr(cookie.get("appver"), "3.1.35"),
                valueOr(cookie.get("versioncode"), "205293"),
                valueOr(cookie.get("buildver"), "")
        );
        DeviceCtx device = new DeviceCtx(
                firstNonBlank(cookie.get("deviceId"), cookie.get("sDeviceId"), ""),
                valueOr(cookie.get("NMTID"), ""),
                valueOr(cookie.get("clientSign"), ""),
                firstNonBlank(cookie.get("mode"), cookie.get("mobilename"), ""),
                valueOr(cookie.get("_ntes_nnid"), ","),
                valueOr(cookie.get("_ntes_nuid"), ""),
                valueOr(cookie.get("__csrf"), ""),
                valueOr(cookie.get("os"), "pc"),
                valueOr(cookie.get("osver"), "Microsoft-Windows-10-Professional-build-19045-64bit")
        );
        AuthCtx auth = new AuthCtx(
                valueOr(cookie.get("uid"), ""),
                valueOr(cookie.get("MUSIC_U"), ""),
                valueOr(cookie.get("JSESSIONID-WYYY"), ""),
                valueOr(cookie.get("vipType"), "")
        );
        return new Ctx(app, device, auth, System.currentTimeMillis(), 10000 + NcmSession.randomInt(90000));
    }

    public static JsonObject buildPlv(Ctx ctx, JsonObject song, JsonObject source) {
        long now = System.currentTimeMillis();
        JsonObject data = new JsonObject();
        data.addProperty("mode", "circulation");
        data.addProperty("download", 0);
        data.addProperty("alg", "");
        data.addProperty("status", "front");
        data.addProperty("id", str(song, "id"));
        data.addProperty("bitrate", numLong(song, "bitrate"));
        data.addProperty("type", "song");
        data.addProperty("is_listentogether", 0);
        data.addProperty("source", str(source, "name"));
        data.addProperty("is_heart", 0);
        data.addProperty("resource_ratio", "");
        data.addProperty("resource_time", numLong(song, "time"));
        data.addProperty("musiceffect_id", "");
        data.addProperty("app_mode", 2);
        data.addProperty("bitrate_level", str(song, "level"));
        data.addProperty("_addrefer", "[F:63][" + now + "#933#" + ctx.app().version() + "#" + ctx.app().versionCode()
                + "#c9156c3][e][2][23][cell_pc_songlist_song:2|page_pc_songlist_songflow|page_mine_like_music]["
                + str(song, "id") + ":song:x:x|:::|" + str(source, "id") + ":list::]");
        JsonArray multiRefers = new JsonArray();
        multiRefers.add("[F:26][s][18][_ai]");
        multiRefers.add("[F:26][s][12][_ai]");
        multiRefers.add("[F:63][" + now + "#933#" + ctx.app().version() + "#" + ctx.app().versionCode()
                + "#c9156c3][e][2][8][cell_pc_main_tab_entrance:6|page_pc_main_tab][我喜欢的音乐:spm::|:::]");
        multiRefers.add("[F:26][s][5][_ai]");
        multiRefers.add("[F:26][s][0][_ai]");
        data.add("_multirefers", multiRefers);
        data.addProperty("vipType", ctx.auth().vipType());
        data.addProperty("fee", 1);
        data.addProperty("file", 4);
        data.addProperty("rightSource", 0);
        data.addProperty("sourceId", str(source, "id"));
        data.addProperty("sourcetype", str(source, "type"));
        data.addProperty("libra_abt", "");
        data.addProperty("channel", ctx.app().channel());
        data.addProperty("curStartChannel", "");
        return data;
    }

    public static JsonObject buildPld(Ctx ctx, JsonObject song, JsonObject source, long played) {
        long now = System.currentTimeMillis();
        JsonObject data = new JsonObject();
        data.addProperty("mode", "circulation");
        data.addProperty("download", 0);
        data.addProperty("alg", "");
        data.addProperty("status", "front");
        data.addProperty("id", str(song, "id"));
        data.addProperty("time", played);
        data.addProperty("type", "song");
        data.addProperty("is_listentogether", 0);
        data.addProperty("source", str(source, "name"));
        data.addProperty("is_heart", 0);
        data.addProperty("realtime", played);
        data.addProperty("resource_ratio", "");
        data.addProperty("resource_time", numLong(song, "time"));
        data.addProperty("musiceffect_id", "1001");
        data.addProperty("app_mode", 1);
        data.addProperty("lyricseffect", "default");
        data.addProperty("displayMode", "classic");
        data.addProperty("bitrate", numLong(song, "bitrate"));
        data.addProperty("bitrate_level", str(song, "level"));
        data.addProperty("_addrefer", "[F:63][" + now + "#616#" + ctx.app().version() + "#" + ctx.app().versionCode()
                + "#c9156c3][e][2][92][btn_pc_cover_play|cell_pc_songlist_song:6|page_pc_songlist_songflow|page_mine_like_music][:::|"
                + str(song, "id") + ":song:x:x|:::|" + str(source, "id") + ":list::]");
        JsonArray multiRefers = new JsonArray();
        multiRefers.add("[F:26][s][87][_ai]");
        multiRefers.add("[F:26][s][81][_ai]");
        multiRefers.add("[F:26][s][75][_ai]");
        multiRefers.add("[F:26][s][69][_ai]");
        multiRefers.add("[F:26][s][63][_ai]");
        data.add("_multirefers", multiRefers);
        data.addProperty("vipType", ctx.auth().vipType());
        data.addProperty("fee", 8);
        data.addProperty("file", 4);
        data.addProperty("rightSource", 0);
        data.addProperty("sourceId", str(source, "id"));
        data.addProperty("sourcetype", str(source, "type"));
        data.addProperty("end", "interrupt");
        data.addProperty("libra_abt", "");
        data.addProperty("channel", ctx.app().channel());
        data.addProperty("curStartChannel", "");
        return data;
    }

    public static String buildCookieStr(Ctx ctx) {
        List<String> parts = List.of(
                "JSESSIONID-WYYY=" + ctx.auth().sessionId(),
                "MUSIC_U=" + ctx.auth().token(),
                "NMTID=" + ctx.device().ti(),
                "WEVNSM=" + ctx.app().nsm(),
                "WNMCID=" + ctx.app().cid(),
                "__csrf=" + ctx.device().csrf(),
                "__remember_me=true",
                "_iuqxldmzr_=33",
                "_ntes_nnid=" + ctx.device().nnid(),
                "_ntes_nuid=" + ctx.device().nuid(),
                "appver=" + ctx.app().version() + "." + ctx.app().versionCode(),
                "channel=" + ctx.app().channel(),
                "clientSign=" + ctx.device().sign(),
                "deviceId=" + ctx.device().id(),
                "mode=" + ctx.device().model(),
                "ntes_kaola_ad=1",
                "os=" + ctx.device().systemType(),
                "osver=" + ctx.device().systemVersion()
        );
        return String.join("; ", parts);
    }

    public static String buildMetaJson(Ctx ctx) {
        JsonObject meta = new JsonObject();
        meta.addProperty("JSESSIONID-WYYY", ctx.auth().sessionId());
        meta.addProperty("MUSIC_U", ctx.auth().token());
        meta.addProperty("NMTID", ctx.device().ti());
        meta.addProperty("WEVNSM", ctx.app().nsm());
        meta.addProperty("WNMCID", ctx.app().cid());
        meta.addProperty("__csrf", ctx.device().csrf());
        meta.addProperty("_iuqxldmzr_", "33");
        meta.addProperty("_ntes_nnid", ctx.device().nnid());
        meta.addProperty("_ntes_nuid", ctx.device().nuid());
        meta.addProperty("appver", ctx.app().version() + "." + ctx.app().versionCode());
        meta.addProperty("channel", ctx.app().channel());
        meta.addProperty("clientSign", ctx.device().sign());
        meta.addProperty("deviceId", ctx.device().id());
        meta.addProperty("mode", ctx.device().model());
        meta.addProperty("ntes_kaola_ad", "1");
        meta.addProperty("os", ctx.device().systemType());
        meta.addProperty("osver", ctx.device().systemVersion());
        return JsonUtil.gson.toJson(meta);
    }

    static UploadResult doUpload(Ctx ctx, String metaJson, String body, String cookieStr) throws Exception {
        byte[] payload = encryptNCBL(metaJson.getBytes(StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8));
        String boundary = UUID.randomUUID().toString().replace("-", "");
        String fileName = "op_" + (10000 + NcmSession.randomInt(90000)) + "_0_" + (NcmSession.randomInt(Integer.MAX_VALUE - 1) + 1);
        byte[] multipartBody = buildMultipart(payload, boundary, fileName);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://clientlog3.music.163.com/api/clientlog/encrypt/upload?multiupload=true"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Referer", "https://music.163.com/di")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/" + ctx.app().version())
                .header("Accept-Language", "zh-CN,zh;q=0.8")
                .header("Cookie", cookieStr)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonObject respBody;
        try {
            respBody = JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (Exception e) {
            respBody = new JsonObject();
            respBody.addProperty("code", response.statusCode());
            respBody.addProperty("msg", response.body());
        }
        boolean success = false;
        if (respBody.has("code") && respBody.get("code").getAsInt() == 200
                && respBody.has("data") && respBody.get("data").isJsonObject()) {
            JsonElement files = respBody.getAsJsonObject("data").get("successfiles");
            if (files != null && files.isJsonArray()) {
                for (JsonElement file : files.getAsJsonArray()) {
                    if (file.getAsString().equals(fileName)) {
                        success = true;
                    }
                }
            }
        }
        return new UploadResult(success, fileName, payload.length, respBody);
    }

    static byte[] buildMultipart(byte[] payload, String boundary, String fileName) {
        String headerLines = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: multipart/form-data\r\n\r\n";
        String footer = "\r\n--" + boundary + "--\r\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(headerLines.getBytes(StandardCharsets.UTF_8));
        out.write(payload, 0, payload.length);
        out.writeBytes(footer.getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    public static JsonObject scrobbleV1(JsonObject query, String rawCookie) {
        JsonObject body = new JsonObject();
        long songId = longOr(query, "id", 0);
        if (songId == 0) {
            body.addProperty("code", 400);
            body.addProperty("msg", "缺少有效的 id (歌曲ID)");
            return body;
        }
        long playTime = longOr(query, "time", 0);
        if (playTime <= 0) {
            body.addProperty("code", 400);
            body.addProperty("msg", "缺少有效的 time (播放时长)");
            return body;
        }
        long totalTime = longOr(query, "total", playTime);
        if (totalTime == 0) {
            totalTime = playTime;
        }
        String sourceId = firstNonBlank(strOrNull(query, "sourceid"), strOrNull(query, "sourceId"), "");
        String sourceName = firstNonBlank(strOrNull(query, "source"), "list");
        Map<String, String> cookieObj = NcmCookies.parseCookie(rawCookie == null ? "" : rawCookie);
        cookieObj.put("os", "pc");
        Ctx ctx = extractContext(cookieObj);
        if (ctx.auth().token().isEmpty() && rawCookie != null && !rawCookie.isEmpty()) {
            ctx = withToken(ctx, cookieObj.getOrDefault("MUSIC_U", ""));
        }
        if (ctx.auth().token().isEmpty()) {
            body.addProperty("code", 401);
            body.addProperty("msg", "缺少 MUSIC_U 鉴权令牌");
            return body;
        }
        JsonObject song = new JsonObject();
        song.addProperty("id", songId);
        song.addProperty("name", valueOr(strOrNull(query, "name"), ""));
        song.addProperty("artist", valueOr(strOrNull(query, "artist"), ""));
        long bitrate = longOr(query, "bitrate", 320);
        song.addProperty("bitrate", bitrate == 0 ? 320 : bitrate);
        song.addProperty("level", firstNonBlank(strOrNull(query, "level"), "exhigh"));
        song.addProperty("vip", boolOr(query, "vip"));
        song.addProperty("time", totalTime);
        JsonObject source = new JsonObject();
        source.addProperty("id", sourceId.isEmpty() ? String.valueOf(songId) : sourceId);
        source.addProperty("type", "track");
        source.addProperty("name", sourceName);
        String metaJson = buildMetaJson(ctx);
        String cookieStr = buildCookieStr(ctx);
        long ts = System.currentTimeMillis() / 1000;
        long played = Math.min(playTime, totalTime);
        String plvBody = ts + "\u0001_plv\u0001" + JsonUtil.gson.toJson(buildPlv(ctx, song, source));
        String pldBody = ts + "\u0001_pld\u0001" + JsonUtil.gson.toJson(buildPld(ctx, song, source, played));
        try {
            UploadResult plv = doUpload(ctx, metaJson, plvBody, cookieStr);
            if (!plv.success()) {
                JsonObject fail = new JsonObject();
                int code = plv.respBody().has("code") ? plv.respBody().get("code").getAsInt() : -1;
                String rateMsg = "";
                if (plv.respBody().has("data") && plv.respBody().get("data").isJsonObject()
                        && plv.respBody().getAsJsonObject("data").has("rate")) {
                    rateMsg = " (rate=" + plv.respBody().getAsJsonObject("data").get("rate").getAsString() + ")";
                }
                fail.addProperty("code", code);
                fail.addProperty("msg", "PLV 上报失败" + rateMsg);
                fail.add("details", plv.respBody());
                return fail;
            }
            UploadResult pld = doUpload(ctx, metaJson, pldBody, cookieStr);
            if (!pld.success()) {
                JsonObject fail = new JsonObject();
                int code = pld.respBody().has("code") ? pld.respBody().get("code").getAsInt() : -1;
                JsonObject details = new JsonObject();
                details.add("plv", plv.respBody());
                details.add("pld", pld.respBody());
                fail.addProperty("code", code);
                fail.addProperty("msg", "PLV 成功但 PLD 失败");
                fail.add("details", details);
                return fail;
            }
            body.addProperty("code", 200);
            body.add("data", new com.google.gson.JsonPrimitive("scrobble_v1 上报成功"));
            JsonObject details = new JsonObject();
            JsonObject plvInfo = new JsonObject();
            plvInfo.addProperty("fileName", plv.fileName());
            plvInfo.addProperty("payloadSize", plv.payloadSize());
            JsonObject pldInfo = new JsonObject();
            pldInfo.addProperty("fileName", pld.fileName());
            pldInfo.addProperty("payloadSize", pld.payloadSize());
            details.add("plv", plvInfo);
            details.add("pld", pldInfo);
            body.add("details", details);
            return body;
        } catch (Exception e) {
            LOGGER.warn("scrobble upload failed", e);
            body.addProperty("code", 502);
            body.addProperty("msg", "请求异常: " + e.getMessage());
            return body;
        }
    }

    private static Ctx withToken(Ctx ctx, String token) {
        AuthCtx auth = new AuthCtx(ctx.auth().id(), token, ctx.auth().sessionId(), ctx.auth().vipType());
        return new Ctx(ctx.app(), ctx.device(), auth, ctx.startTime(), ctx.processId());
    }

    private static int readUInt32LE(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8) | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static int readUInt16LE(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static void writeUInt32LE(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
        data[offset + 2] = (byte) (value >>> 16);
        data[offset + 3] = (byte) (value >>> 24);
    }

    private static void writeUInt16LE(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
    }

    private static void writeUInt16LE(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void writeUInt32LE(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private static String str(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        return element.isJsonPrimitive() ? element.getAsJsonPrimitive().getAsString() : element.toString();
    }

    private static long numLong(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return 0;
        }
        try {
            return element.getAsLong();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String strOrNull(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        return element.isJsonPrimitive() ? element.getAsJsonPrimitive().getAsString() : null;
    }

    private static long longOr(JsonObject object, String field, long fallback) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsLong();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static boolean boolOr(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonPrimitive()) {
            var primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            if (primitive.isString()) {
                return "true".equals(primitive.getAsString());
            }
        }
        return false;
    }

    private static String valueOr(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return values[values.length - 1];
    }
}
