package indi.etern.musichud.server.api.impl.ncm.direct;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

// QR PNG data URLs replacing the `qrcode` npm dependency used by login_qr_create.
public final class NcmQr {
    private static final int SCALE = 8;

    private NcmQr() {
    }

    public static String toDataUrl(String text) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 4);
            hints.put(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8);
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
            byte[] png = encodePng(matrix);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate QR code", e);
        }
    }

    static byte[] encodePng(BitMatrix matrix) {
        int modulesX = matrix.getWidth();
        int modulesY = matrix.getHeight();
        int width = modulesX * SCALE;
        int height = modulesY * SCALE;
        ByteArrayOutputStream raw = new ByteArrayOutputStream(height * (1 + width * 3));
        for (int y = 0; y < height; y++) {
            raw.write(0);
            int moduleY = y / SCALE;
            for (int x = 0; x < width; x++) {
                boolean black = matrix.get(x / SCALE, moduleY);
                byte value = black ? 0 : (byte) 0xFF;
                raw.write(value);
                raw.write(value);
                raw.write(value);
            }
        }
        byte[] scanlines = raw.toByteArray();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeInt32(ihdr, width);
        writeInt32(ihdr, height);
        ihdr.write(8);
        ihdr.write(2);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        writeChunk(png, "IHDR".getBytes(StandardCharsets.US_ASCII), ihdr.toByteArray());
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(scanlines);
        deflater.finish();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) {
            int produced = deflater.deflate(buffer);
            compressed.write(buffer, 0, produced);
        }
        deflater.end();
        writeChunk(png, "IDAT".getBytes(StandardCharsets.US_ASCII), compressed.toByteArray());
        writeChunk(png, "IEND".getBytes(StandardCharsets.US_ASCII), new byte[0]);
        return png.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, byte[] type, byte[] data) {
        writeInt32(out, data.length);
        out.write(type, 0, type.length);
        out.write(data, 0, data.length);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(data);
        ByteArrayOutputStream crcBytes = new ByteArrayOutputStream();
        writeInt32(crcBytes, (int) crc.getValue());
        out.writeBytes(crcBytes.toByteArray());
    }

    private static void writeInt32(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }
}
