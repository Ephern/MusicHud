package indi.etern.musichud.client.ui.components;

import com.mojang.blaze3d.platform.NativeImage;
import icyllis.modernui.core.Context;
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
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
    private static final long INITIAL_RETRY_MS = 2000;
    private static final long MAX_RETRY_MS = 30000;
    private long retryDelayMs = INITIAL_RETRY_MS;
    private final Runnable retryDownload = () -> {
        pendingDownloadUrl = null;
        updateHeadImage();
    };
    private String pendingDownloadUrl;
    private CompletableFuture<?> pendingDownload;
    private long downloadGeneration;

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
        cancelPendingDownload();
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
        cancelPendingDownload();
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
            if (skin1 != null && !skin1.equals(skin)) {
                cancelPendingDownload();
                skin = skin1;
            }
        } else {
            skin = null;
        }
        if (skin == null) {
            faceView.setImageDrawable(null);
            hatView.setImageDrawable(null);
            lastRenderedSkin = null;
            if (pendingDownloadUrl != null) cancelPendingDownload();
            return;
        }
        if (skin.equals(lastRenderedSkin) || pendingDownloadUrl != null || !isAttachedToWindow()) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;

        NativeImage skinImage = null;
        boolean readFromStream = false;
        try {
            var texture = minecraft.getTextureManager().getTexture(skin);
            if (texture instanceof DynamicTexture dt) {
                skinImage = dt.getPixels();
            } else if (texture instanceof HttpTexture ht) {
                String url = extractTextureUrl(ht);
                if (url != null) {
                    pendingDownloadUrl = url;
                    pendingDownload = downloadAndRenderSkin(url, skin);
                    return;
                }
            } else {
                try {
                    var resource = minecraft.getResourceManager()
                            .getResource(skin).orElse(null);
                    if (resource != null) {
                        try (InputStream stream = resource.open()) {
                            skinImage = NativeImage.read(stream);
                            readFromStream = true;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            if (skinImage == null) return;

            renderFromNativeImage(skinImage, skin);
        } finally {
            if (readFromStream) {
                skinImage.close();
            }
        }
    }

    private void renderFromNativeImage(NativeImage skinImage, ResourceLocation skin) {
        try (NativeImage faceNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false);
             NativeImage hatNat = new NativeImage(NativeImage.Format.RGBA, HEAD_SIZE, HEAD_SIZE, false)) {
            skinImage.copyRect(faceNat, SKIN_FACE_U, SKIN_FACE_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);
            skinImage.copyRect(hatNat, SKIN_HAT_U, SKIN_HAT_V, 0, 0, HEAD_SIZE, HEAD_SIZE, false, false);

            var bitmap = ImageUtils.convertNativeImageToBitmap(faceNat);
            var resources = getContext().getResources();
            Image faceImage = Image.createTextureFromBitmap(bitmap);
            bitmap = ImageUtils.convertNativeImageToBitmap(hatNat);
            Image hatImage = Image.createTextureFromBitmap(bitmap);
            if (faceImage != null && hatImage != null) {
                var faceDrawable = new ImageDrawable(resources, faceImage);
                var hatDrawable = new ImageDrawable(resources, hatImage);
                faceDrawable.setFilter(false);
                hatDrawable.setFilter(false);
                faceView.setImageDrawable(faceDrawable);
                hatView.setImageDrawable(hatDrawable);
                lastRenderedSkin = skin;
            }
        } catch (Exception ignored) {
        }
    }

    private CompletableFuture<?> downloadAndRenderSkin(String url, ResourceLocation skin) {
        long generation = downloadGeneration;
        return ImageUtils.downloadAsync(url).whenComplete((data, failure) ->
                MuiModApi.postToUiThread(() -> {
                    // A queued callback can outlive a reset, even when the next URL is identical.
                    if (generation != downloadGeneration || !skin.equals(this.skin)) return;
                    pendingDownload = null;
                    if (failure != null) {
                        logger.debug("Failed to download skin: {}", url, failure);
                    } else {
                        try {
                            var image = data.getTexture().getPixels();
                            if (image != null) renderFromNativeImage(image, skin);
                        } catch (RuntimeException e) {
                            logger.debug("Failed to render skin from download: {}", url, e);
                        }
                    }
                    if (skin.equals(lastRenderedSkin)) {
                        pendingDownloadUrl = null;
                        retryDelayMs = INITIAL_RETRY_MS;
                        updateAvatarReady();
                    } else {
                        // Keep the URL latched until the timer fires, including on an idle screen.
                        postDelayed(retryDownload, retryDelayMs);
                        retryDelayMs = Math.min(MAX_RETRY_MS, retryDelayMs * 2);
                    }
                }));
    }

    private void cancelPendingDownload() {
        downloadGeneration++;
        removeCallbacks(retryDownload);
        retryDelayMs = INITIAL_RETRY_MS;
        if (pendingDownload != null) {
            pendingDownload.cancel(true);
            pendingDownload = null;
        }
        pendingDownloadUrl = null;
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
}
