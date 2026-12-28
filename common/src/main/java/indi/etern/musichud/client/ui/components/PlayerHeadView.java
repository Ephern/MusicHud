package indi.etern.musichud.client.ui.components;

import com.mojang.blaze3d.platform.NativeImage;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.ImageDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageView;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.utils.image.ImageUtils;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

public class PlayerHeadView extends FrameLayout {
    private static final int HEAD_SIZE = 8;
    private static final int SKIN_FACE_U = 8;
    private static final int SKIN_FACE_V = 8;
    private static final int SKIN_HAT_U = 40;
    private static final int SKIN_HAT_V = 8;
    private static final float FACE_SCALE = 0.87f;
    private static final Logger logger = MusicHud.getLogger(PlayerHeadView.class);
    private static final long RETRY_DELAY_MS = 2000;
    // Only the UI thread touches the map. Views share a read, never a mutable NativeImage.
    private static final Map<ResourceLocation, CompletableFuture<Image>> PENDING = new HashMap<>();
    private ResourceLocation pendingSkin;
    private long generation;
    private final Runnable retry = () -> {
        pendingSkin = null;
        updateHeadImage();
    };
    private static final VarHandle HTTP_TEXTURE_URL_HANDLE;

    static {
        VarHandle handle = null;
        try {
            for (Field f : HttpTexture.class.getDeclaredFields()) {
                if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                    MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(HttpTexture.class, MethodHandles.lookup());
                    handle = lookup.unreflectVarHandle(f);
                    break;
                }
            }
        } catch (Throwable t) {
            logger.error("Failed to init VarHandle for HttpTexture url", t);
        }
        HTTP_TEXTURE_URL_HANDLE = handle;
    }

    private final ImageView faceView;
    private final ImageView hatView;
    @Getter
    private Supplier<ResourceLocation> playerSkinSupplier;
    @Setter
    @Getter
    private ResourceLocation skin;
    private ResourceLocation lastRenderedSkin;
    @Getter
    private boolean avatarReady;
    private @Nullable Runnable onAvatarStateChanged;
    private final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
        updateHeadImage();
        return true;
    };

    public PlayerHeadView(Context context) {
        super(context);
        faceView = new ImageView(context);
        faceView.setScaleType(ImageView.ScaleType.FIT_XY);
        hatView = new ImageView(context);
        hatView.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(faceView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        addView(hatView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int w = right - left;
        int h = bottom - top;
        if (w > 0 && h > 0) {
            faceView.setPivotX(w / 2f);
            faceView.setPivotY(h / 2f);
            faceView.setScaleX(FACE_SCALE);
            faceView.setScaleY(FACE_SCALE);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastRenderedSkin = null;
        getViewTreeObserver().addOnPreDrawListener(preDrawListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelRequest();
        super.onDetachedFromWindow();
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
    }

    public void setPlayerSkinSupplier(@Nullable Supplier<ResourceLocation> playerSkinSupplier) {
        this.playerSkinSupplier = playerSkinSupplier;
        if (playerSkinSupplier == null) {
            resetSkin();
        } else {
            updateHeadImage();
        }
    }

    public void setOnAvatarStateChangedListener(@Nullable Runnable listener) {
        onAvatarStateChanged = listener;
    }

    /**
     * Drops the latched skin; a transient lookup failure must keep the current head on screen.
     */
    public void resetSkin() {
        cancelRequest();
        skin = null;
        lastRenderedSkin = null;
        faceView.setImageDrawable(null);
        hatView.setImageDrawable(null);
        updateAvatarReady();
    }

    private void updateAvatarReady() {
        boolean ready = faceView.getDrawable() != null;
        if (ready == avatarReady) return;
        avatarReady = ready;
        if (onAvatarStateChanged != null) {
            onAvatarStateChanged.run();
        }
    }

    private void updateHeadImage() {
        try {
            refreshHeadImage();
        } finally {
            updateAvatarReady();
        }
    }

    private void refreshHeadImage() {
        if (playerSkinSupplier != null) {
            var skin1 = playerSkinSupplier.get();
            if (skin1 != null) {
                skin = skin1;
            }
        } else {
            skin = null;
        }
        if (skin == null) {
            if (pendingSkin != null || lastRenderedSkin != null) resetSkin();
            return;
        }
        if (skin.equals(pendingSkin)) return;
        if (pendingSkin != null) cancelRequest();
        if (skin.equals(lastRenderedSkin) || !isAttachedToWindow()) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;

        ResourceLocation requested = skin;
        long request = ++generation;
        pendingSkin = requested;
        var read = PENDING.computeIfAbsent(requested, id ->
                minecraft.submit(() -> loadHeadPixels(minecraft, id))
                        .thenCompose(readPixels -> readPixels.thenApply(Optional::ofNullable))
                        .thenApplyAsync(bitmap -> {
                            if (bitmap.isEmpty()) return null;
                            try (Bitmap pixels = bitmap.get()) {
                                return Image.createTextureFromBitmap(pixels);
                            }
                        }, MuiModApi::postToUiThread));
        read.whenCompleteAsync((head, error) -> {
            PENDING.remove(requested, read);
            if (request != generation || !requested.equals(skin)) return;
            if (error != null) {
                logger.debug("Failed to read player head {}", requested, error);
            }
            try {
                if (head != null) {
                    renderHead(head);
                    lastRenderedSkin = requested;
                    pendingSkin = null;
                    updateAvatarReady();
                    return;
                }
            } catch (RuntimeException e) {
                logger.warn("Failed to render player head {}", requested, e);
            }
            // Keep pendingSkin latched so pre-draw cannot retry every frame.
            postDelayed(retry, RETRY_DELAY_MS);
        }, MuiModApi::postToUiThread);
    }

    private void cancelRequest() {
        generation++;
        pendingSkin = null;
        removeCallbacks(retry);
    }

    @Nullable
    private static String extractTextureUrl(HttpTexture texture) {
        if (HTTP_TEXTURE_URL_HANDLE == null) return null;
        try {
            return (String) HTTP_TEXTURE_URL_HANDLE.get(texture);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static CompletableFuture<Bitmap> loadHeadPixels(Minecraft minecraft, ResourceLocation id) {
        AbstractTexture texture = minecraft.getTextureManager().getTexture(id);
        if (texture instanceof DynamicTexture dynamic) {
            NativeImage image = dynamic.getPixels();
            return CompletableFuture.completedFuture(image == null ? null : copyHead(image));
        }
        if (texture instanceof HttpTexture http) {
            // 1.21.1 keeps the URL, not the downloaded pixels. Decode on the download executor.
            String url = extractTextureUrl(http);
            if (url != null) {
                return ImageUtils.downloadAsync(url, (ignored, stream) -> readHead(stream, id));
            }
        }
        var resource = minecraft.getResourceManager().getResource(id);
        if (resource.isEmpty()) return CompletableFuture.completedFuture(null);
        try (InputStream stream = resource.get().open()) {
            return CompletableFuture.completedFuture(readHead(stream, id));
        } catch (IOException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static @Nullable Bitmap readHead(InputStream stream, ResourceLocation id) {
        try (NativeImage image = NativeImage.read(stream)) {
            return copyHead(image);
        } catch (IOException e) {
            logger.debug("Failed to read skin resource {}", id, e);
            return null;
        }
    }

    private static @Nullable Bitmap copyHead(NativeImage image) {
        if (image.format() != NativeImage.Format.RGBA
                || image.getWidth() < SKIN_HAT_U + HEAD_SIZE || image.getHeight() < SKIN_HAT_V + HEAD_SIZE) {
            return null;
        }
        // Copy both layers while the source image is still valid.
        try (Bitmap skin = ImageUtils.convertNativeImageToBitmap(image);
             Bitmap head = Bitmap.createBitmap(2 * HEAD_SIZE, HEAD_SIZE, Bitmap.Format.RGBA_8888)) {
            skin.getPixels(head, 0, 0, SKIN_FACE_U, SKIN_FACE_V, HEAD_SIZE, HEAD_SIZE);
            skin.getPixels(head, HEAD_SIZE, 0, SKIN_HAT_U, SKIN_HAT_V, HEAD_SIZE, HEAD_SIZE);
            head.setImmutable();
            return head.clone();
        }
    }

    private void renderHead(Image head) {
        var resources = getContext().getResources();
        var faceDrawable = new ImageDrawable(resources, head);
        var hatDrawable = new ImageDrawable(resources, head);
        faceDrawable.setSrcRect(0, 0, HEAD_SIZE, HEAD_SIZE);
        hatDrawable.setSrcRect(HEAD_SIZE, 0, 2 * HEAD_SIZE, HEAD_SIZE);
        faceDrawable.setFilter(false);
        hatDrawable.setFilter(false);
        faceView.setImageDrawable(faceDrawable);
        hatView.setImageDrawable(hatDrawable);
    }
}
