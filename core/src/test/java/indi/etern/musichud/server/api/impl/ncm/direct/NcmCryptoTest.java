package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NcmCryptoTest {
    // Vectors generated from api-enhanced util/crypto.js (Node).
    @Test
    void xeapiSignMatchesNodeVector() {
        assertEquals("Z9T+aFZBr0nWVV5WMzIyYWvtSQUx7ysC9WcxILLfs2c=", NcmCrypto.xeapiSign("1700000000000", "0123456789012345"));
    }

    @Test
    void decryptXeapiPublicKeyMatchesNodeVector() {
        String encrypted = "fg3bMGN10rCVft4IRwdaiUgDslDTW2VCC1hF/mIlIfCD0SrWVLZHgGPd1Cql5M4FRCvDPLNrwaP1w9Z0ydqcz+ZKMnkPkMlHOE4kmDXTNQ3UZTOGT7BJdeRKN7kKXfRe";
        JsonObject parsed = NcmCrypto.decryptXeapiPublicKey(encrypted);
        assertEquals("dGVzdC1wdWJsaWMta2V5LTMyLWJ5dGVzLXBhZCEh", parsed.get("publicKey").getAsString());
        assertEquals("test-sk-value", parsed.get("sk").getAsString());
        assertEquals(7, parsed.get("version").getAsInt());
    }

    @Test
    void eapiParamsMatchesNodeVector() {
        JsonObject data = new JsonObject();
        data.addProperty("a", 1);
        String expected = "7D398AA5036D61F11B22021C618C2424C901A350CC91B2C34DCFBFD4739BC5AB9B13F34AFEC3DA8E69251F8EB21D1A11CE36A19E1147CF0B2FA08192E6F66FFA747857A29F7163DEC249322B4C0BCE0F0276D92DE19422DF519034E7554D8CEA";
        assertEquals(expected, NcmCrypto.eapiParams("/api/song/detail", data));
    }

    @Test
    void xeapiMidTransformPrefixesRandomBlock() {
        // The 16-byte random block is prepended so the server can invert xor+rotation.
        byte[] input = new byte[32];
        byte[] transformed = NcmCrypto.xeapiMidTransform(input);
        assertEquals(input.length + 16, transformed.length);
    }

    @Test
    void weapiLayersRoundTrip() {
        String secret = "0123456789abcdef";
        NcmCrypto.WeapiResult result = NcmCrypto.weapiWithSecret("{\"hello\":\"world\"}", secret);
        assertEquals(256, result.encSecKey().length());
        byte[] layer1 = NcmCrypto.aesCbcDecrypt(Base64.getDecoder().decode(result.params()),
                secret.getBytes(StandardCharsets.UTF_8), "0102030405060708".getBytes(StandardCharsets.UTF_8));
        byte[] layer2 = NcmCrypto.aesCbcDecrypt(Base64.getDecoder().decode(new String(layer1, StandardCharsets.UTF_8)),
                "0CoJUm6Qyw8W8jud".getBytes(StandardCharsets.UTF_8), "0102030405060708".getBytes(StandardCharsets.UTF_8));
        assertEquals("{\"hello\":\"world\"}", new String(layer2, StandardCharsets.UTF_8));
        assertTrue(result.encSecKey().matches("[0-9a-f]+"));
    }
}
