package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.etern.musichud.throwable.ApiException;
import indi.etern.musichud.utils.JsonUtil;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.NamedParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.zip.GZIPInputStream;

// weapi/eapi/xeapi ported from api-enhanced util/crypto.js.
public final class NcmCrypto {
    private static final byte[] IV = "0102030405060708".getBytes(StandardCharsets.UTF_8);
    private static final byte[] PRESET_KEY = "0CoJUm6Qyw8W8jud".getBytes(StandardCharsets.UTF_8);
    private static final byte[] EAPI_KEY = "e82ckenh8dichen8".getBytes(StandardCharsets.UTF_8);
    private static final byte[] XEAPI_STATIC_KEY = hexToBytes("ab1d5a430f6bb04a3f01e81ddd72bd916d5ce591248ac128714806d7f8fb1b84");
    private static final String XEAPI_SIGN_KEY = "mUHCwVNWJbunMqAHf5MImuirT6plvs6VSFW62MGHstFQxhBGdEoIhLItH3djc4+FB/OKty3+lL2rGeoFBpVe5g==";
    private static final byte[] X25519_SPKI_PREFIX = hexToBytes("302a300506032b656e032100");
    private static final String BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final PublicKey WEAPI_PUBLIC_KEY = loadWeapiPublicKey();
    private static final SecureRandom RANDOM = new SecureRandom();

    public record WeapiResult(String params, String encSecKey) {
    }

    public record XeapiKeyState(String publicKey, String sk, String version) {
    }

    public record XeapiParams(String c, String s, String r) {
    }

    private NcmCrypto() {
    }

    private static PublicKey loadWeapiPublicKey() {
        try {
            String pem = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFbt7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB";
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pem)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to load weapi public key", e);
        }
    }

    public static byte[] aesCbcEncrypt(byte[] data, byte[] key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new javax.crypto.spec.IvParameterSpec(iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] aesCbcDecrypt(byte[] data, byte[] key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new javax.crypto.spec.IvParameterSpec(iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] aesEcbEncrypt(byte[] key, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] aesEcbDecrypt(byte[] key, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String randomSecretKey() {
        StringBuilder builder = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            builder.append(BASE62.charAt(RANDOM.nextInt(62)));
        }
        return builder.toString();
    }

    public static WeapiResult weapi(JsonObject data) {
        return weapiWithSecret(JsonUtil.gson.toJson(data), randomSecretKey());
    }

    static WeapiResult weapiWithSecret(String text, String secretKey) {
        byte[] first = aesCbcEncrypt(text.getBytes(StandardCharsets.UTF_8), PRESET_KEY, IV);
        byte[] second = aesCbcEncrypt(Base64.getEncoder().encodeToString(first).getBytes(StandardCharsets.UTF_8),
                secretKey.getBytes(StandardCharsets.UTF_8), IV);
        String reversed = new StringBuilder(secretKey).reverse().toString();
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, WEAPI_PUBLIC_KEY);
            byte[] encrypted = cipher.doFinal(reversed.getBytes(StandardCharsets.UTF_8));
            return new WeapiResult(Base64.getEncoder().encodeToString(second), bytesToHex(encrypted));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String eapiParams(String uri, JsonObject data) {
        String text = JsonUtil.gson.toJson(data);
        String digest = md5Hex("nobody" + uri + "use" + text + "md5forencrypt");
        String payload = uri + "-36cd479b6b5-" + text + "-36cd479b6b5-" + digest;
        return bytesToHex(aesEcbEncrypt(EAPI_KEY, payload.getBytes(StandardCharsets.UTF_8))).toUpperCase();
    }

    public static String eapiResDecryptToString(String hexCipher) {
        return new String(aesEcbDecrypt(EAPI_KEY, hexToBytes(hexCipher.trim())), StandardCharsets.UTF_8);
    }

    public static String md5Hex(String text) {
        try {
            return bytesToHex(MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String xeapiSign(String timestamp, String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(XEAPI_SIGN_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal((timestamp + nonce).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static JsonObject decryptXeapiPublicKey(String encryptedData) {
        byte[] plain = aesEcbDecrypt(XEAPI_STATIC_KEY, Base64.getDecoder().decode(encryptedData));
        return JsonParser.parseString(new String(plain, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    public static byte[] xeapiMidTransform(byte[] ciphertext) {
        byte[] random = NcmSession.randomBytes(16);
        byte[] xored = new byte[ciphertext.length];
        for (int i = 0; i < ciphertext.length; i++) {
            xored[i] = (byte) (ciphertext[i] ^ random[i & 0x0F]);
        }
        int rot = xored.length == 0 ? 0 : (random[0] & 0x0F) % xored.length;
        byte[] rotated = new byte[random.length + xored.length];
        System.arraycopy(random, 0, rotated, 0, random.length);
        System.arraycopy(xored, rot, rotated, random.length, xored.length - rot);
        System.arraycopy(xored, 0, rotated, random.length + xored.length - rot, rot);
        return rotated;
    }

    private static byte[] deriveX25519AesKey(byte[] sharedSecret, byte[] ephemeralPublic) {
        try {
            Mac prkMac = Mac.getInstance("HmacSHA256");
            prkMac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
            byte[] prk = prkMac.doFinal(sharedSecret.length == 0 ? new byte[32] : sharedSecret);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            mac.update(ephemeralPublic);
            byte[] out = mac.doFinal(new byte[]{1});
            byte[] key = new byte[16];
            System.arraycopy(out, 0, key, 0, 16);
            return key;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] xeapiEncryptS(byte[] dynamicKey, XeapiKeyState state, String os) {
        try {
            byte[] peerRaw = Base64.getDecoder().decode(state.publicKey());
            byte[] spki = new byte[X25519_SPKI_PREFIX.length + peerRaw.length];
            System.arraycopy(X25519_SPKI_PREFIX, 0, spki, 0, X25519_SPKI_PREFIX.length);
            System.arraycopy(peerRaw, 0, spki, X25519_SPKI_PREFIX.length, peerRaw.length);
            PublicKey peerKey = KeyFactory.getInstance("XDH").generatePublic(new X509EncodedKeySpec(spki));
            KeyPairGenerator generator = KeyPairGenerator.getInstance("XDH");
            generator.initialize(new NamedParameterSpec("X25519"));
            KeyPair ephemeral = generator.generateKeyPair();
            byte[] ephemeralEncoded = ephemeral.getPublic().getEncoded();
            byte[] ephemeralRaw = new byte[32];
            System.arraycopy(ephemeralEncoded, ephemeralEncoded.length - 32, ephemeralRaw, 0, 32);
            KeyAgreement agreement = KeyAgreement.getInstance("XDH");
            agreement.init(ephemeral.getPrivate());
            agreement.doPhase(peerKey, true);
            byte[] shared = agreement.generateSecret();
            byte[] aesKey = deriveX25519AesKey(shared, ephemeralRaw);
            byte[] iv = NcmSession.randomBytes(12);
            String plaintext = Base64.getEncoder().encodeToString(dynamicKey) + "|" + os + "|" + (state.sk() == null ? "" : state.sk());
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(ephemeralRaw);
            out.write(iv);
            out.write(encrypted);
            return out.toByteArray();
        } catch (GeneralSecurityException | java.io.IOException e) {
            throw new IllegalStateException("xeapiEncryptS failed", e);
        }
    }

    static String buildXeapiPlaintext(String queryString, String formContent) {
        LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        fields.put("queryString", queryString);
        if (formContent != null && !formContent.isEmpty()) {
            fields.put("content", formContent);
        }
        JsonObject object = new JsonObject();
        for (var entry : fields.entrySet()) {
            object.addProperty(entry.getKey(), entry.getValue());
        }
        return JsonUtil.gson.toJson(object);
    }

    public static XeapiParams xeapi(LinkedHashMap<String, String> formData, XeapiKeyState state,
                                    byte[] sessionKeyOrNull, String sessionId, String os) {
        boolean hasSessionKey = sessionKeyOrNull != null && sessionKeyOrNull.length > 0;
        byte[] dynamicKey = hasSessionKey ? sessionKeyOrNull : NcmSession.randomBytes(16);
        String formContent = NcmCookies.formBody(formData);
        String plaintext = buildXeapiPlaintext("e_r=true", formContent);
        byte[] c = aesEcbEncrypt(dynamicKey,
                xeapiMidTransform(aesEcbEncrypt(XEAPI_STATIC_KEY, plaintext.getBytes(StandardCharsets.UTF_8))));
        byte[] s = xeapiEncryptS(dynamicKey, state, os);
        String rText = state.version() + "|" + (hasSessionKey ? sessionId : "");
        byte[] r = aesEcbEncrypt(XEAPI_STATIC_KEY, rText.getBytes(StandardCharsets.UTF_8));
        return new XeapiParams(Base64.getUrlEncoder().withoutPadding().encodeToString(c),
                Base64.getEncoder().encodeToString(s), Base64.getEncoder().encodeToString(r));
    }

    public static JsonObject xeapiResDecrypt(byte[] body) {
        byte[] decrypted = aesEcbDecrypt(EAPI_KEY, body);
        byte[] plain = decrypted;
        if (decrypted.length >= 2 && (decrypted[0] & 0xFF) == 0x1F && (decrypted[1] & 0xFF) == 0x8B) {
            try (GZIPInputStream gzip = new GZIPInputStream(new java.io.ByteArrayInputStream(decrypted))) {
                plain = gzip.readAllBytes();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("xeapi response gunzip failed", e);
            }
        }
        return JsonParser.parseString(new String(plain, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    public static XeapiKeyState fetchXeapiKeyState(HttpClient client, String deviceId, String currentKeyVersion) {
        try {
            String nonce = generateNonce();
            String timestamp = String.valueOf(System.currentTimeMillis());
            LinkedHashMap<String, String> form = new LinkedHashMap<>();
            form.put("appVersion", "9.5.61");
            form.put("currentKeyVersion", currentKeyVersion == null ? "" : currentKeyVersion);
            form.put("deviceId", deviceId == null ? "" : deviceId);
            form.put("nonce", nonce);
            form.put("os", "android");
            form.put("requestType", "active");
            form.put("signature", xeapiSign(timestamp, nonce));
            form.put("t1", "");
            form.put("t2", "");
            form.put("timestamp", timestamp);
            form.put("uid", "");
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create("https://interface.music.163.com/api/bsr/sk/get"))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "NeteaseMusic/9.5.61.260802021928(9005061);Dalvik/2.1.0 (Linux; U; Android 12; HBN-AL00 Build/cd737a2.0)")
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(NcmCookies.formBody(form), StandardCharsets.UTF_8));
            if (deviceId != null && !deviceId.isEmpty()) {
                builder.header("Cookie", "deviceId=" + NcmCookies.encodeURIComponent(deviceId));
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
            if (root.get("code") == null || root.get("code").getAsInt() != 200
                    || root.get("data") == null || !root.get("data").isJsonObject()
                    || root.getAsJsonObject("data").get("encryptedData") == null) {
                throw new ApiException("xeapi public key request failed");
            }
            JsonObject data = root.getAsJsonObject("data");
            String signature = data.has("signature") && data.get("signature").isJsonPrimitive()
                    ? data.get("signature").getAsString() : null;
            String responseTimestamp = scalarString(data.get("timestamp"));
            if (signature == null || responseTimestamp == null || !xeapiSign(responseTimestamp, nonce).equals(signature)) {
                throw new ApiException("xeapi public key response signature mismatch");
            }
            JsonObject publicKey = decryptXeapiPublicKey(data.get("encryptedData").getAsString());
            if (!publicKey.has("sk") || publicKey.get("sk").isJsonNull()) {
                throw new ApiException("xeapi public key response missing sk");
            }
            String version = publicKey.has("version") ? scalarString(publicKey.get("version")) : "";
            return new XeapiKeyState(publicKey.get("publicKey").getAsString(), publicKey.get("sk").getAsString(),
                    version == null ? "" : version);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new indi.etern.musichud.throwable.ApiTransportException(e);
        }
    }

    static String scalarString(com.google.gson.JsonElement element) {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return null;
        }
        return element.getAsJsonPrimitive().getAsString();
    }

    private static String generateNonce() {
        StringBuilder builder = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            builder.append(RANDOM.nextInt(10));
        }
        return builder.toString();
    }

    static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    static String bytesToHex(byte[] data) {
        StringBuilder builder = new StringBuilder(data.length * 2);
        for (byte b : data) {
            builder.append(Character.forDigit((b >> 4) & 0xF, 16));
            builder.append(Character.forDigit(b & 0xF, 16));
        }
        return builder.toString();
    }
}
