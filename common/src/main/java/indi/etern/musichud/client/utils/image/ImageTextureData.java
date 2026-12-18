package indi.etern.musichud.client.utils.image;

import com.mojang.blaze3d.platform.NativeImage;
import icyllis.modernui.graphics.Bitmap;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.client.audio.NowPlayingInfo;
import lombok.AccessLevel;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureResources;

import java.io.Closeable;
import java.lang.ref.Cleaner;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

@Getter
public final class ImageTextureData implements Closeable {
    private final String source;
    private final TextureResources texture;
    private final NativeImage pixels;
    @Getter(AccessLevel.NONE)
    private final AtomicBoolean closed = new AtomicBoolean();
    private static final Cleaner CLEANER = Cleaner.create();
    private final Cleaner.Cleanable cleanable;

    public ImageTextureData(
            String source, TextureResources texture, NativeImage pixels
    ) {
        this.source = source;
        this.texture = texture;
        this.pixels = pixels;
        this.cleanable = CLEANER.register(this, () -> {
            try {
                //noinspection ResultOfMethodCallIgnored
                Minecraft.getInstance().submit(() -> closeOnce(closed, texture, pixels));
            } catch (Exception ignored) {}
        });
    }

    private static void closeOnce(AtomicBoolean closed, TextureResources texture, NativeImage pixels) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            texture.close();
        } finally {
            pixels.close();
        }
    }

    private void scheduleClose() {
        if (closed.get()) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        Minecraft.getInstance().submit(() -> closeOnce(closed, texture, pixels));
    }

    @Override
    public void close() {
        MusicDetail currentlyPlayingMusicDetail = NowPlayingInfo.getInstance().getCurrentlyPlayingMusicDetail();
        if (currentlyPlayingMusicDetail != null) {
            String nowPlayingAlbumUrl = currentlyPlayingMusicDetail.getAlbum().getPicUrl();
            if (nowPlayingAlbumUrl.equals(source) || source.contains(nowPlayingAlbumUrl)) {
                AtomicReference<BiConsumer<MusicDetail, MusicDetail>> atomicListenerReference = new AtomicReference<>();
                atomicListenerReference.set((previous, current) -> {
                    NowPlayingInfo.getInstance().getMusicSwitchListener().remove(atomicListenerReference.get());
                    scheduleClose();
                });
                NowPlayingInfo.getInstance().getMusicSwitchListener().add(atomicListenerReference.get());
            } else {
                scheduleClose();
            }
        } else {
            scheduleClose();
        }
    }

    /**
     * Closes the GPU texture immediately, without the "still playing" deferral of {@link #close()}.
     * Must run on the render thread.
     */
    public void closeDirect() {
        closeOnce(closed, texture, pixels);
    }

    public Bitmap convertToBitmap() {
        if (pixels == null || pixels.isClosed()) {
            return null;
        }
        return ImageUtils.convertNativeImageToBitmap(pixels);
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (obj == null || obj.getClass() != this.getClass()) return false;
        var that = (ImageTextureData) obj;
        return Objects.equals(this.source, that.source) &&
                Objects.equals(this.texture, that.texture);
    }

    @Override
    public int hashCode() {
        return Objects.hash(source, texture);
    }

    @Override
    public String toString() {
        return "ImageTextureData[" +
                "source=" + source + ", " +
                "texture=" + texture + ']';
    }
}
