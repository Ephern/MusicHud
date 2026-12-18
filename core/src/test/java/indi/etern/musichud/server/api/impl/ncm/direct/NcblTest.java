package indi.etern.musichud.server.api.impl.ncm.direct;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NcblTest {
    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // Vector generated from api-enhanced util/ncbl.js (Node).
    @Test
    void chacha20MatchesNodeVector() {
        byte[] key = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
        byte[] nonce = hex("000000090000004a00000000");
        String plaintext = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.";
        byte[] cipher = Ncbl.chacha20(key, 1, nonce, plaintext.getBytes(StandardCharsets.UTF_8));
        assertEquals("5c90838db44879743e6bfd58c64e05a8a2bc91a913af0e23704acfbaa0b80d3da1a20b2027b893302ee29e63f9c222c1da67f0b5fe7928dfaea2a391cd251c2164e4fa5756b9da6e8ca5dc908c44cbf6e93ea6b4cc406988d7da69bf795bf19b84539df73bd9b3e9ca4d03bc0a586ff528dc",
                bytesToHex(cipher));
    }

    @Test
    void rsaWrapMatchesNodeVector() {
        byte[] keyA = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
        assertEquals("dda20437ce173c34273cb03bffb85db8f3ce53bc2f1334a752303d26890094af",
                bytesToHex(Ncbl.rsaWrap(keyA)));
    }

    @Test
    void encryptNcblFrameDecodes() throws Exception {
        byte[] keyA = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
        byte[] uuid = hex("00112233445566778899aabbccddeeff");
        String meta = "{\"MUSIC_U\":\"token\"}";
        String body = "12345\u0001_plv\u0001{\"id\":\"1\"}";
        byte[] encrypted = Ncbl.encryptNCBL(meta.getBytes(StandardCharsets.UTF_8),
                body.getBytes(StandardCharsets.UTF_8), keyA.clone(), uuid.clone(), 7);
        assertEquals("NCBL", new String(encrypted, 0, 4, StandardCharsets.US_ASCII));
        int version = readLe32(encrypted, 4);
        int headerLen = readLe16(encrypted, 8);
        assertEquals(3, version);
        byte[] keyB = Arrays.copyOfRange(encrypted, 26, 58);
        assertArrayEquals(Ncbl.rsaWrap(keyA), keyB);
        assertEquals(7, readLe32(encrypted, 58));
        assertEquals(7, readLe32(encrypted, 62));
        byte[] nonce = Arrays.copyOfRange(uuid, 0, 12);
        int counter = readLe32(uuid, 12) >>> 2;
        int metaCipherLen = readLe16(encrypted, 72);
        byte[] metaCipher = Arrays.copyOfRange(encrypted, 74, 74 + metaCipherLen);
        String metaPlain = new String(Ncbl.chacha20(keyB, counter, nonce, metaCipher), StandardCharsets.UTF_8);
        assertEquals(meta, metaPlain);
        int frameLen = readLe16(encrypted, headerLen);
        int seq = readLe32(encrypted, headerLen + 2);
        assertEquals(7, seq);
        byte[] frameCipher = Arrays.copyOfRange(encrypted, headerLen + 6, headerLen + 6 + frameLen);
        byte[] compressed = Ncbl.chacha20(keyA, counter, nonce, frameCipher);
        byte[] plain;
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            plain = gzip.readAllBytes();
        }
        assertEquals(body, new String(plain, StandardCharsets.UTF_8));
        assertEquals(encrypted.length, headerLen + 6 + frameLen);
    }

    private static int readLe16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static int readLe32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static String bytesToHex(byte[] data) {
        StringBuilder builder = new StringBuilder();
        for (byte b : data) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }
}
