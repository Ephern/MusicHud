package indi.etern.musichud.client.utils.image;

import com.mojang.blaze3d.platform.NativeImage;
import icyllis.modernui.graphics.Bitmap;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

public final class PlayerHeadPixels {
    public static final int SIZE = 8;
    private static final Map<Identifier, Bitmap> DOWNLOADED = new HashMap<>();

    private PlayerHeadPixels() {}

    public static void capture(Identifier id, NativeImage image) {
        if (!id.getPath().startsWith("skins/")) return;
        Bitmap pixels = extract(image);
        if (pixels == null) return;
        synchronized (DOWNLOADED) {
            Bitmap previous = DOWNLOADED.put(id, pixels);
            if (previous != null) previous.close();
        }
    }

    /** Bitmap.clone retains the shared pixels. The UI closes its own handle after upload. */
    public static @Nullable Bitmap acquire(Identifier id) {
        synchronized (DOWNLOADED) {
            Bitmap pixels = DOWNLOADED.get(id);
            return pixels == null ? null : pixels.clone();
        }
    }

    public static void clear() {
        synchronized (DOWNLOADED) {
            DOWNLOADED.values().forEach(Bitmap::close);
            DOWNLOADED.clear();
        }
    }

    public static @Nullable Bitmap extract(NativeImage image) {
        if (image.format() != NativeImage.Format.RGBA || image.getWidth() < 48 || image.getHeight() < 16) {
            return null;
        }
        // Pack the face and hat side by side before vanilla closes the borrowed skin.
        try (Bitmap skin = ImageUtils.convertNativeImageToBitmap(image);
             Bitmap head = Bitmap.createBitmap(2 * SIZE, SIZE, Bitmap.Format.RGBA_8888)) {
            skin.getPixels(head, 0, 0, 8, 8, SIZE, SIZE);
            skin.getPixels(head, SIZE, 0, 40, 8, SIZE, SIZE);
            head.setImmutable();
            return head.clone();
        }
    }
}
