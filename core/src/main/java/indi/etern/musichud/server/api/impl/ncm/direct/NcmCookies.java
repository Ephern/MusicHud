package indi.etern.musichud.server.api.impl.ncm.direct;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

// Cookie/header construction ported from api-enhanced util/request.js + util/index.js.
public final class NcmCookies {
    private static final Pattern DOMAIN_ATTR = Pattern.compile("\\s*Domain=[^;,]+;?");

    private record OsPreset(String os, String appver, String osver, String channel) {
    }

    private static final OsPreset PC = new OsPreset("pc", "3.1.17.204416", "Microsoft-Windows-10-Professional-build-19045-64bit", "netease");
    private static final Map<String, OsPreset> OS_MAP = Map.of(
            "pc", PC,
            "linux", new OsPreset("linux", "1.2.1.0428", "Deepin 20.9", "netease"),
            "android", new OsPreset("android", "8.20.20.231215173437", "14", "xiaomi"),
            "iphone", new OsPreset("iphone", "9.0.90", "16.2", "distribution"),
            "osx", new OsPreset("osx", "3.1.10.5100", "15.5", "netease")
    );

    public record ProcessContext(String globalDeviceId, String anonymousToken, String capturedNmtid,
                                 boolean probeNmtid) {
    }

    private NcmCookies() {
    }

    public static LinkedHashMap<String, String> parseCookie(String cookie) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        if (cookie == null || cookie.isEmpty()) {
            return result;
        }
        for (String item : cookie.split(";")) {
            int separator = item.indexOf('=');
            if (separator > 0) {
                result.put(item.substring(0, separator).trim(), item.substring(separator + 1).trim());
            }
        }
        return result;
    }

    public static LinkedHashMap<String, String> processCookie(Map<String, String> cookie, String crypto,
                                                              ProcessContext context) {
        LinkedHashMap<String, String> processed = new LinkedHashMap<>(cookie);
        long now = System.currentTimeMillis();
        String freshNuid = NcmSession.randomHex(32);
        OsPreset os = OS_MAP.getOrDefault(cookie.getOrDefault("os", ""), PC);
        processed.put("__remember_me", "true");
        processed.put("ntes_kaola_ad", "1");
        processed.put("_ntes_nuid", blankTo(cookie.get("_ntes_nuid"), freshNuid));
        processed.put("_ntes_nnid", blankTo(cookie.get("_ntes_nnid"), freshNuid + "," + now));
        processed.put("WNMCID", blankTo(cookie.get("WNMCID"), NcmSession.wnmcid()));
        processed.put("WEVNSM", blankTo(cookie.get("WEVNSM"), "1.0.0"));
        processed.put("osver", blankTo(cookie.get("osver"), os.osver()));
        processed.put("deviceId", blankTo(cookie.get("deviceId"), context.globalDeviceId() == null ? "" : context.globalDeviceId()));
        processed.put("os", blankTo(cookie.get("os"), os.os()));
        processed.put("channel", blankTo(cookie.get("channel"), os.channel()));
        processed.put("appver", blankTo(cookie.get("appver"), os.appver()));
        if (!blank(cookie.get("NMTID"))) {
            processed.put("NMTID", cookie.get("NMTID"));
        } else if (!blank(context.capturedNmtid())) {
            processed.put("NMTID", context.capturedNmtid());
        } else if (!context.probeNmtid() || !"eapi".equals(crypto)) {
            processed.put("NMTID", "00O" + NcmSession.randomHex(19));
        }
        if (blank(processed.get("MUSIC_U"))) {
            if (!blank(processed.get("MUSIC_A"))) {
                // keep caller-provided anonymous token
            } else if (!blank(context.anonymousToken())) {
                processed.put("MUSIC_A", context.anonymousToken());
            }
        }
        return processed;
    }

    public static LinkedHashMap<String, String> buildEapiHeader(Map<String, String> cookie, String requestId,
                                                                String antiCheatTokenOrNull) {
        LinkedHashMap<String, String> header = new LinkedHashMap<>();
        header.put("osver", valueOr(cookie.get("osver"), ""));
        header.put("deviceId", valueOr(cookie.get("deviceId"), ""));
        header.put("os", valueOr(cookie.get("os"), ""));
        header.put("appver", valueOr(cookie.get("appver"), ""));
        header.put("versioncode", blankTo(cookie.get("versioncode"), "140"));
        header.put("mobilename", valueOr(cookie.get("mobilename"), ""));
        header.put("buildver", blankTo(cookie.get("buildver"), String.valueOf(System.currentTimeMillis() / 1000)));
        header.put("resolution", blankTo(cookie.get("resolution"), "1920x1080"));
        header.put("__csrf", valueOr(cookie.get("__csrf"), ""));
        header.put("channel", valueOr(cookie.get("channel"), ""));
        header.put("requestId", requestId);
        if (!blank(cookie.get("MUSIC_U"))) {
            header.put("MUSIC_U", cookie.get("MUSIC_U"));
        }
        if (!blank(cookie.get("MUSIC_A"))) {
            header.put("MUSIC_A", cookie.get("MUSIC_A"));
        }
        if (antiCheatTokenOrNull != null) {
            header.put("X-antiCheatToken", antiCheatTokenOrNull);
        }
        if (!blank(cookie.get("NMTID"))) {
            header.put("NMTID", cookie.get("NMTID"));
        }
        return header;
    }

    public static String cookieObjToString(Map<String, String> cookie) {
        List<String> parts = new ArrayList<>(cookie.size());
        for (Map.Entry<String, String> entry : cookie.entrySet()) {
            parts.add(encodeURIComponent(entry.getKey()) + "=" + encodeURIComponent(entry.getValue()));
        }
        return String.join("; ", parts);
    }

    public static String createHeaderCookie(Map<String, String> header) {
        return cookieObjToString(header);
    }

    public static String cleanSetCookie(String raw) {
        return DOMAIN_ATTR.matcher(raw).replaceAll("");
    }

    public static String extractCookieValue(List<String> cookies, String name) {
        for (String cookie : cookies) {
            for (String part : cookie.split(";")) {
                String trimmed = part.trim();
                if (trimmed.startsWith(name + "=")) {
                    return trimmed.substring(name.length() + 1).trim();
                }
            }
        }
        return null;
    }

    public static String formBody(LinkedHashMap<String, String> fields) {
        List<String> parts = new ArrayList<>(fields.size());
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            parts.add(formEncode(entry.getKey()) + "=" + formEncode(entry.getValue()));
        }
        return String.join("&", parts);
    }

    // JS encodeURIComponent.
    public static String encodeURIComponent(String value) {
        StringBuilder builder = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if (isUriComponentUnreserved(c)) {
                builder.append((char) c);
            } else {
                builder.append('%').append(String.format("%02X", c));
            }
        }
        return builder.toString();
    }

    // JS URLSearchParams (application/x-www-form-urlencoded) serialization.
    public static String formEncode(String value) {
        StringBuilder builder = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if (c == ' ') {
                builder.append('+');
            } else if (isFormUnreserved(c)) {
                builder.append((char) c);
            } else {
                builder.append('%').append(String.format("%02X", c));
            }
        }
        return builder.toString();
    }

    private static boolean isUriComponentUnreserved(int c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_' || c == '.' || c == '!' || c == '~' || c == '*' || c == '\'' || c == '(' || c == ')';
    }

    private static boolean isFormUnreserved(int c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '*' || c == '-' || c == '.' || c == '_';
    }

    private static boolean blank(String value) {
        return value == null || value.isEmpty();
    }

    private static String blankTo(String value, String fallback) {
        return blank(value) ? fallback : value;
    }

    private static String valueOr(String value, String fallback) {
        return value == null ? fallback : value;
    }
}
