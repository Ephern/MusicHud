package indi.etern.musichud.server.api.impl.ncm.direct;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NcmCookiesTest {
    @Test
    void encodeURIComponentMatchesJs() {
        assertEquals("a%20b%2Bc%2Fd%3D'x'()~*!", NcmCookies.encodeURIComponent("a b+c/d='x'()~*!"));
    }

    @Test
    void formEncodeMatchesUrlSearchParams() {
        assertEquals("a+b%2Bc%2Fd%3D%27x%27%28%29%7E*%21", NcmCookies.formEncode("a b+c/d='x'()~*!"));
    }

    @Test
    void parseCookieKeepsEqualsInValue() {
        Map<String, String> parsed = NcmCookies.parseCookie("MUSIC_U=ab=c; x = 1 ;empty=");
        assertEquals("ab=c", parsed.get("MUSIC_U"));
        assertEquals("1", parsed.get("x"));
    }

    @Test
    void processAddsAnonymousTokenWhenLoggedOut() {
        LinkedHashMap<String, String> processed = NcmCookies.processCookie(Map.of(), "eapi",
                new NcmCookies.ProcessContext("dev-1", "anon-token", null, false));
        assertEquals("anon-token", processed.get("MUSIC_A"));
        assertEquals("dev-1", processed.get("deviceId"));
        assertEquals("true", processed.get("__remember_me"));
        assertTrue(processed.get("NMTID").startsWith("00O"));
        assertEquals(41, processed.get("NMTID").length());
    }

    @Test
    void processKeepsMusicUAndProbesNmtid() {
        LinkedHashMap<String, String> processed = NcmCookies.processCookie(Map.of("MUSIC_U", "real-token"), "eapi",
                new NcmCookies.ProcessContext("dev-1", "anon-token", null, true));
        assertEquals("real-token", processed.get("MUSIC_U"));
        assertFalse(processed.containsKey("MUSIC_A"));
        assertFalse(processed.containsKey("NMTID"));
    }

    @Test
    void osPresetDefaultsApply() {
        LinkedHashMap<String, String> processed = NcmCookies.processCookie(Map.of("os", "android"), "weapi",
                new NcmCookies.ProcessContext("dev-1", null, null, false));
        assertEquals("8.20.20.231215173437", processed.get("appver"));
        assertEquals("14", processed.get("osver"));
        assertEquals("xiaomi", processed.get("channel"));
    }

    @Test
    void eapiHeaderDefaults() {
        LinkedHashMap<String, String> header = NcmCookies.buildEapiHeader(
                Map.of("MUSIC_U", "u-token", "os", "pc"), "123_0001", null);
        assertEquals("140", header.get("versioncode"));
        assertEquals("1920x1080", header.get("resolution"));
        assertEquals("u-token", header.get("MUSIC_U"));
        assertFalse(header.containsKey("X-antiCheatToken"));
    }
}
