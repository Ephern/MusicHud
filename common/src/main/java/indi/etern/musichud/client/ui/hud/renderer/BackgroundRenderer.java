package indi.etern.musichud.client.ui.hud.renderer;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.audio.SpectrumSnapshot;
import indi.etern.musichud.client.audio.StreamAudioPlayer;
import indi.etern.musichud.client.ui.hud.layout.Corners;
import indi.etern.musichud.client.ui.hud.layout.doc.BackgroundDoc;
import indi.etern.musichud.client.ui.hud.metadata.BackgroundData;
import indi.etern.musichud.client.ui.hud.metadata.DynamicStatusUniform;
import indi.etern.musichud.client.ui.hud.metadata.SceneRenderData;
import indi.etern.musichud.client.ui.hud.presentation.BackgroundState;
import indi.etern.musichud.client.ui.hud.presentation.TrackArtwork;
import indi.etern.musichud.client.ui.hud.presentation.TrackArtworkStore;
import indi.etern.musichud.client.ui.render.AudioReactiveScale;
import indi.etern.musichud.client.ui.render.FluidBackgroundSettings;
import indi.etern.musichud.client.ui.render.RenderLayer;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.RenderStats;
import indi.etern.musichud.client.ui.render.SceneElementRenderState;
import indi.etern.musichud.client.ui.render.SceneRenderContext;
import indi.etern.musichud.client.ui.render.SceneStyle;
import indi.etern.musichud.client.ui.render.gpu.DeferredBackdrop;
import indi.etern.musichud.client.ui.render.gpu.PublishedSceneTexture;
import indi.etern.musichud.client.ui.render.gpu.SceneBlur;
import indi.etern.musichud.client.ui.render.gpu.SceneBlurCrop;
import indi.etern.musichud.client.ui.render.gpu.SceneCapture;
import indi.etern.musichud.client.ui.render.gpu.SceneDraw;
import indi.etern.musichud.client.ui.render.gpu.ScenePipelineKey;
import indi.etern.musichud.client.ui.render.gpu.SceneSamplerBinding;
import indi.etern.musichud.client.ui.render.gpu.SceneTextureFormat;
import indi.etern.musichud.client.ui.render.gpu.SceneUniformBinding;
import indi.etern.musichud.client.ui.render.gpu.SceneCoverLayers;
import indi.etern.musichud.client.ui.render.gpu.SceneIndexedDraw;
import indi.etern.musichud.client.ui.render.gpu.SceneCoverSource;
import indi.etern.musichud.client.ui.render.gpu.SceneCoverTransition;
import indi.etern.musichud.client.ui.render.interop.SceneInterop;
import indi.etern.musichud.client.ui.render.gpu.SceneCoverWarpProcedural;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.BlazeSceneCoverSources;
import indi.etern.musichud.client.ui.render.gpu.SceneGpuContext;
import indi.etern.musichud.client.ui.render.gpu.SceneGpuTexture;
import indi.etern.musichud.client.ui.render.pipeline.SceneRenderPipelines;
import indi.etern.musichud.client.ui.render.pipeline.SceneTextureSetup;
import indi.etern.musichud.client.ui.render.pipeline.SceneUniform;
import indi.etern.musichud.client.ui.render.pipeline.Std140Sizes;
import indi.etern.musichud.client.ui.render.pipeline.Std140Writer;
import indi.etern.musichud.client.utils.ui.Transitionable;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class BackgroundRenderer implements RenderLayer, TrackArtworkStore.Holder {
    private static final float EPSILON = 1e-4f;
    private static final Logger LOGGER = MusicHud.getLogger(BackgroundRenderer.class);
    private static final float DRIFT_FREQ_X1 = (float) Math.sqrt(1.5);
    private static final float DRIFT_FREQ_X2 = (float) Math.sqrt(4.3);
    private static final float DRIFT_FREQ_Y1 = (float) Math.sqrt(2.7);
    private static final float DRIFT_FREQ_Y2 = (float) Math.sqrt(4.93);
    private static final float ORBIT_DRIFT_FREQ_SCALE = (float) Math.sqrt(1.2);
    private final BackgroundFrameResolver frameResolver;
    private final BackgroundTarget target;
    private final DeferredBackdrop deferredBackdrop = new DeferredBackdrop();
    private final SceneCapture sceneCapture = new SceneCapture();
    private final SceneBlur backgroundBlur = new SceneBlur();
    private final SceneBlurCrop backgroundCrop = new SceneBlurCrop();
    private final SceneBlur fluidBlur = new SceneBlur();
    private final SceneCoverTransition sceneCoverTransition = new SceneCoverTransition();
    private final SceneCoverWarpProcedural sceneCoverWarpProcedural;
    private final SceneCoverLayers sceneCoverLayers = new SceneCoverLayers();
    private SceneRenderData currentData;
    private BackgroundDoc backgroundDoc = BackgroundDoc.DEFAULT;
    private SceneStyle planeStyle;
    private final DynamicStatusUniform dynamicStatusUniform = DynamicStatusUniform.getInstance();
    /** Consecutive frames in which this renderer produced no background. */
    private int skippedFrames;
    private SceneGpuTexture backgroundBake;
    private SceneGpuContext bakeOwner;
    private int backgroundBakeWidth;
    private int backgroundBakeHeight;
    private final List<SceneGpuTexture> retiredBakes = new ArrayList<>();

    public BackgroundRenderer(BackgroundTarget target) {
        this.target = target;
        this.sceneCoverWarpProcedural = new SceneCoverWarpProcedural();
        this.frameResolver = new BackgroundFrameResolver(target);
    }

    public void configure(SceneRenderData data) {
        configure(data, BackgroundDoc.DEFAULT, null);
    }

    public void configure(SceneRenderData data, BackgroundDoc doc) {
        configure(data, doc, null);
    }

    public void configure(SceneRenderData data, BackgroundDoc doc, SceneStyle planeStyle) {
        this.currentData = data;
        this.backgroundDoc = doc == null ? BackgroundDoc.DEFAULT : doc;
        this.planeStyle = planeStyle;
    }

    private float effectiveMix() {
        return backgroundDoc.mix() < 0 ? frameResolver.fluidOpacityConfig()
                : Math.clamp(backgroundDoc.mix(), 0f, 1f);
    }

    private float effectiveVividnessMix() {
        return backgroundDoc.vividnessMix() < 0 ? 0f
                : Math.clamp(backgroundDoc.vividnessMix(), 0f, 1f);
    }

    private float effectiveBlackOverlay() {
        return backgroundDoc.blackOverlay() < 0 ? frameResolver.samplingBlackOverlay()
                : Math.clamp(backgroundDoc.blackOverlay(), 0f, 1f);
    }

    /** Sampling blur in physical pixels; an unset per-box value keeps the configured default. */
    private int effectiveSceneBlurRadius() {
        float blur = backgroundDoc.blur();
        return blur < 0 ? frameResolver.sceneBlurRadius()
                : Math.clamp(Math.round(blur), 0, 1024);
    }

    /**
     * Overall fluid brightness. An unset per-box {@code darken} keeps the global default; a set
     * one replaces it, so the value is authoritative instead of stacking on top of the adjust.
     */
    private float effectiveBrightness() {
        float darken = backgroundDoc.darken();
        return darken < 0 ? FluidBackgroundSettings.BACKGROUND_OVERALL_BRIGHTNESS
                : 1f - Math.clamp(darken, 0f, 1f);
    }

    /** Releases every offscreen target; they are re-created lazily. */
    public void release() {
        sceneCapture.release();
        backgroundBlur.release();
        backgroundCrop.release();
        fluidBlur.release();
        sceneCoverTransition.release();
        sceneCoverWarpProcedural.reset();
        sceneCoverLayers.release();
        deferredBackdrop.release();
    }

    /** Drops the cover crossfade state, so a paused renderer does not keep the artwork alive. */
    public void releaseCoverState() {
        sceneCoverTransition.release();
        skippedFrames = 0;
    }

    @Override
    public boolean holdsCover(TrackArtwork artwork) {
        return artwork != null && sceneCoverTransition.holds(artwork.background());
    }

    @Override
    public void render(SceneRenderContext context) {
        if (currentData == null) return;

        SceneStyle style = currentData.getHudStyle();
        if (style != null) {
            style.pushClip(context);
        }
        try {
            var transition = currentData.getTransitionableBackground();
            if (transition != null) {
                dynamicStatusUniform.setTransitionable(transition);
            }
            if (renderFluidBackground(context, style)) {
                context.nextStratum();
                return;
            }
            renderSolidFallback(context, style);
        } finally {
            if (style != null) {
                style.popClip(context);
            }
        }
    }

    /** Builds the offscreen chain; timed here so the GUI background reaches the stats too. */
    public boolean renderFluidBackground(SceneRenderContext context, SceneStyle style) {
        return renderFluidBackground(context, style, null);
    }

    public boolean renderFluidBackground(SceneRenderContext context, SceneStyle style,
                                         @Nullable PublishedSceneTexture background) {
        long startNanos = System.nanoTime();
        try {
            TrackArtworkStore.getInstance().addHolder(this);
            boolean rendered = buildFluidBackground(context, style, background);
            if (rendered) {
                skippedFrames = 0;
            } else if (++skippedFrames >= 2) {
                // Idle: drop the cover source so the artwork can be released.
                sceneCoverTransition.release();
            }
            return rendered;
        } finally {
            RenderStats.addOffscreenNanos(System.nanoTime() - startNanos);
        }
    }

    private boolean buildFluidBackground(SceneRenderContext context, SceneStyle style,
                                         @Nullable PublishedSceneTexture background) {
        if (style == null || style.getWidth() <= 0 || style.getHeight() <= 0
                || style.getAlpha() <= EPSILON) return false;

        SceneGpuContext gpu;
        try {
            gpu = RenderRuntime.getInstance().gpu();
        } catch (RuntimeException failure) {
            LOGGER.debug("Scene capture is unavailable", failure);
            return false;
        }
        SceneGpuContext.MainColorSource source = gpu.mainColorSource();
        if (source == null) return false;
        SceneCapture.Region region = captureRegion(context, style, source);
        if (region == null) return false;
        SceneCapture.Region plane = planeRegion(context, source, region);

        int canvasWidth = (int) Math.ceil(region.width());
        int canvasHeight = (int) Math.ceil(region.height());
        float time = MusicHud.getRunningMillis() / 1000f;

        float fluidOpacityConfig = effectiveMix();
        SceneCoverTransition.Frame coverFrame;
        SceneGpuTexture cover = null;
        float masterOpacity = 0f;
        if (fluidOpacityConfig > EPSILON) {
            long transitionStart = System.nanoTime();
            ResolvedCover resolvedCover = resolveCoverImages();
            if (resolvedCover != null) {
                coverFrame = sceneCoverTransition.update(
                        gpu, resolvedCover.source(), resolvedCover.changedAtMillis(),
                        coverTargetLongEdge(region), time);
                cover = coverFrame.cover();
                masterOpacity = fluidOpacityConfig * coverFrame.opacityScale();
            }
            RenderStats.phaseTransitionNanos(System.nanoTime() - transitionStart);
        }

        float layerOpacity = FluidBackgroundSettings.COVER_LAYER_OPACITY;
        BackgroundFramePlan plan = frameResolver.plan(
                style, source, cover != null, masterOpacity, effectiveVividnessMix(),
                effectiveBlackOverlay(), effectiveSceneBlurRadius());
        boolean fluidWanted = plan.fluidWanted();
        float audioScale = fluidWanted ? audioReactiveScaleTimed() : 1f;

        float brightness = effectiveBrightness();
        boolean flipY = gpu.passOutputMirrored();
        // The main target can only be sampled once its pass is closed, so the GUI stage runs when
        // the GUI is submitted: after the world for the HUD, after the screen's own passes here.
        if (target == BackgroundTarget.GUI) {
            if (!plan.samplingWanted()) {
                SceneGpuTexture fluid = buildFluid(gpu, cover, plane, region, canvasWidth,
                        canvasHeight, time, layerOpacity, plan.fluidBlurRadius(), audioScale);
                if (fluid != null) {
                    SceneCoverWarpProcedural.Frame warp;
                    long warpStart = System.nanoTime();
                    warp = sceneCoverWarpProcedural.prepare(gpu, time);
                    RenderStats.phaseWarpNanos(System.nanoTime() - warpStart);
                    BackgroundLayers layers = new BackgroundLayers(fluid, fluid, warp,
                            new BackgroundAdjustUniform(brightness, true, plan.samplingBlackOverlay(),
                                    false, plan.masterOpacity(), plan.vividnessMix(),
                                    warp == null ? 0 : warp.gate(), flipY));
                    long submitStart = System.nanoTime();
                    try {
                        return bakeForLayer(gpu, source, style, layers, background);
                    } finally {
                        RenderStats.phaseSubmitNanos(System.nanoTime() - submitStart);
                    }
                }
            }
            SceneGpuTexture deferredCover = cover;
            gpu.deferBackdrop(() -> composeGuiBackground(gpu, source, style, region, plane,
                    canvasWidth, canvasHeight, time, layerOpacity, deferredCover, audioScale,
                    brightness, flipY, plan, background));
            return true;
        }

        SceneGpuTexture fluid = fluidWanted ? buildFluid(gpu, cover, plane, region, canvasWidth,
                canvasHeight, time, layerOpacity, plan.fluidBlurRadius(), audioScale) : null;
        SceneGpuTexture scene = null;
        if (plan.samplingWanted() || fluid == null) {
            CapturePlan capture = capturePlan(region, source, plan.sceneBlurRadius());
            if (capture == null) return false;
            int downscale = capture.downscale();
            // Extraction precedes world rendering. Only the unwarped scene needs a stable
            // deferred texture. The GUI element samples it after the capture has run.
            int width = capture.needsCrop() ? downscaled(capture.targetWidth(), downscale)
                    : SceneCapture.extent(capture.captureRegion().width(), downscale);
            int height = capture.needsCrop() ? downscaled(capture.targetHeight(), downscale)
                    : SceneCapture.extent(capture.captureRegion().height(), downscale);
            scene = deferredBackdrop.reserve(gpu, width, height);
            if (scene == null) return false;
            int sceneBlurRadius = plan.sceneBlurRadius();
            gpu.deferBackdrop(() -> deferredBackdrop.copy(gpu,
                    sampleScene(gpu, source, capture, sceneBlurRadius, downscale)));
        }

        SceneCoverWarpProcedural.Frame warp = null;
        if (fluid != null) {
            long warpStart = System.nanoTime();
            warp = sceneCoverWarpProcedural.prepare(gpu, time);
            RenderStats.phaseWarpNanos(System.nanoTime() - warpStart);
        }
        // Both samplers must be bound even when a uniform branch skips one of them.
        BackgroundLayers layers = new BackgroundLayers(scene != null ? scene : fluid,
                fluid != null ? fluid : scene, warp, new BackgroundAdjustUniform(
                brightness, fluid != null, plan.samplingBlackOverlay(),
                scene != null, plan.masterOpacity(), plan.vividnessMix(),
                warp == null ? 0 : warp.gate(), flipY));
        long submitStart = System.nanoTime();
        try {
            context.submit(this, new SceneElementRenderState(
                    SceneRenderPipelines.FLUID_BACKGROUND,
                    SceneTextureSetup.doubleTexture(layers.scene(), layers.fluid()),
                    context.currentPose(), style, style, layers.adjust()).withMesh(warp == null ? null : warp.indexed()));
            return true;
        } finally {
            RenderStats.phaseSubmitNanos(System.nanoTime() - submitStart);
        }
    }

    /** Defers sampling the main target and baking the ModernUI layer until GUI submission. */
    private void composeGuiBackground(SceneGpuContext gpu, SceneGpuContext.MainColorSource source,
                                      SceneStyle style, SceneCapture.Region region,
                                      SceneCapture.Region plane, int canvasWidth, int canvasHeight,
                                      float time, float layerOpacity, @Nullable SceneGpuTexture cover,
                                      float audioScale, float brightness, boolean flipY,
                                      BackgroundFramePlan plan,
                                      @Nullable PublishedSceneTexture background) {
        try {
            SceneGpuTexture fluid = plan.fluidWanted()
                    ? buildFluid(gpu, cover, plane, region, canvasWidth, canvasHeight, time,
                            layerOpacity, plan.fluidBlurRadius(), audioScale)
                    : null;
            SceneGpuTexture scene = null;
            if (plan.samplingWanted() || fluid == null) {
                CapturePlan capture = capturePlan(region, source, plan.sceneBlurRadius());
                if (capture == null) return;
                scene = sampleScene(gpu, source, capture, plan.sceneBlurRadius(), capture.downscale());
                if (scene == null) return;
            }
            SceneCoverWarpProcedural.Frame warp = null;
            if (fluid != null) {
                long warpStart = System.nanoTime();
                warp = sceneCoverWarpProcedural.prepare(gpu, time);
                RenderStats.phaseWarpNanos(System.nanoTime() - warpStart);
            }
            BackgroundLayers layers = new BackgroundLayers(scene != null ? scene : fluid,
                    fluid != null ? fluid : scene, warp, new BackgroundAdjustUniform(
                    brightness, fluid != null, plan.samplingBlackOverlay(),
                    scene != null, plan.masterOpacity(), plan.vividnessMix(),
                    warp == null ? 0 : warp.gate(), flipY));
            long submitStart = System.nanoTime();
            try {
                bakeForLayer(gpu, source, style, layers, background);
            } finally {
                RenderStats.phaseSubmitNanos(System.nanoTime() - submitStart);
            }
        } catch (RuntimeException failure) {
            LOGGER.debug("While composing the GUI background", failure);
        }
    }

    private record BackgroundLayers(SceneGpuTexture scene, SceneGpuTexture fluid,
                                    @Nullable SceneCoverWarpProcedural.Frame warp,
                                    BackgroundAdjustUniform adjust) {}

    /** Copies the scene under the HUD, blurs it and crops it to the panel. */
    private @Nullable SceneGpuTexture sampleScene(SceneGpuContext gpu,
                                                  SceneGpuContext.MainColorSource source,
                                                  CapturePlan capturePlan,
                                                  int sceneBlurRadius, int downscale) {
        long captureStart = System.nanoTime();
        SceneGpuTexture captured = sceneCapture.capture(gpu, source,
                capturePlan.captureRegion(), downscale);
        RenderStats.phaseCaptureNanos(System.nanoTime() - captureStart);
        if (captured == null) return null;
        SceneGpuTexture background = captured;
        if (sceneBlurRadius > 0) {
            long sceneBlurStart = System.nanoTime();
            // Sigma is expressed in the (possibly downscaled) capture's pixel space.
            SceneBlur.PendingBlur blur = backgroundBlur.prepare(gpu,
                    captured.width(), captured.height(), sceneBlurRadius / (3f * downscale));
            if (blur != null && blur.apply(gpu, captured)) {
                background = blur.target();
            }
            RenderStats.phaseSceneBlurNanos(System.nanoTime() - sceneBlurStart);
        }
        if (capturePlan.needsCrop()) {
            SceneGpuTexture cropped = backgroundCrop.apply(gpu, background,
                    capturePlan.u0(), capturePlan.v0(), capturePlan.u1(), capturePlan.v1(),
                    downscaled(capturePlan.targetWidth(), downscale),
                    downscaled(capturePlan.targetHeight(), downscale));
            if (cropped == null) return null;
            background = cropped;
        }
        return background;
    }

    /** {@link #audioReactiveScale()} with its own timing, since it takes the audio player lock. */
    private static float audioReactiveScaleTimed() {
        long start = System.nanoTime();
        try {
            return audioReactiveScale();
        } finally {
            RenderStats.phaseAudioNanos(System.nanoTime() - start);
        }
    }

    private SceneGpuTexture buildFluid(SceneGpuContext gpu, SceneGpuTexture cover,
                                       SceneCapture.Region plane, SceneCapture.Region region,
                                       int canvasWidth, int canvasHeight, float time,
                                       float layerOpacity, int fluidBlurRadius, float audioScale) {
        long layersStart = System.nanoTime();
        SceneCoverLayers.CoverUniform uniform = createCoverUniform(
                plane, region, time, cover, layerOpacity, audioScale);
        SceneGpuTexture layers = sceneCoverLayers.apply(gpu, cover, uniform,
                canvasWidth, canvasHeight);
        RenderStats.phaseLayersNanos(System.nanoTime() - layersStart);
        if (layers == null) return null;
        SceneGpuTexture fluid = layers;
        if (fluidBlurRadius > 0) {
            long blurStart = System.nanoTime();
            fluid = blurTexture(fluidBlur, gpu, layers, fluidBlurRadius,
                    Math.max(1, Math.max(canvasWidth, canvasHeight)));
            RenderStats.phaseBlurNanos(System.nanoTime() - blurStart);
        }
        return fluid;
    }

    private static SceneGpuTexture blurTexture(SceneBlur blur, SceneGpuContext gpu,
                                               SceneGpuTexture source, int radius,
                                               int canvasLong) {
        int sourceLong = Math.max(source.width(), source.height());
        float scale = sourceLong / (float) Math.max(1, canvasLong);
        float sigma = (radius / 3f) * scale;
        long allocStart = System.nanoTime();
        SceneBlur.PendingBlur pending = blur.prepare(gpu, source.width(), source.height(), sigma);
        RenderStats.phaseBlurAllocNanos(System.nanoTime() - allocStart);
        if (pending == null) return source;
        long passStart = System.nanoTime();
        boolean applied = pending.apply(gpu, source);
        RenderStats.phaseBlurPassNanos(System.nanoTime() - passStart);
        return applied ? pending.target() : source;
    }

    private static float audioReactiveScale() {
        try {
            SpectrumSnapshot spectrum = StreamAudioPlayer.getInstance().getSpectrum();
            return AudioReactiveScale.compute(spectrum, FluidBackgroundSettings.AUDIO_SCALE_AMOUNT,
                    FluidBackgroundSettings.AUDIO_LOW_WEIGHT,
                    FluidBackgroundSettings.AUDIO_MID_WEIGHT);
        } catch (RuntimeException failure) {
            LOGGER.debug("While reading the audio spectrum", failure);
            return 1f;
        }
    }

    /** Bake directly into the ModernUI layer texture, including its premultiplied mask. */
    private boolean bakeForLayer(SceneGpuContext gpu, SceneGpuContext.MainColorSource source,
                                 SceneStyle style, BackgroundLayers layers,
                                 @Nullable PublishedSceneTexture background) {
        if (background == null) return false;
        int width = source.width();
        int height = source.height();
        if (width <= 0 || height <= 0) return false;
        SceneGpuTexture baked = bakeTarget(gpu, width, height);
        if (baked == null || !SceneInterop.capabilities().canExport()) return false;
        BackgroundBakeUniform uniform = new BackgroundBakeUniform(
                width, height, scaleCorners(style.getCorners(), source.guiScale()),
                style.calcAbsoluteAlpha());
        try {
            var mesh = layers.warp() == null ? null : layers.warp().indexed();
            ScenePipelineKey key = mesh == null ? ScenePipelineKey.SCENE_BACKGROUND_BAKE
                    : ScenePipelineKey.SCENE_BACKGROUND_BAKE_WARP;
            SceneDraw draw = new SceneDraw(baked, gpu.pipeline(key, baked.actualFormat()),
                    List.of(new SceneSamplerBinding("Sampler0", layers.scene()),
                            new SceneSamplerBinding("Sampler1", layers.fluid())),
                    List.of(new SceneUniformBinding(BackgroundBakeUniform.UBO_NAME, uniform),
                            new SceneUniformBinding(BackgroundAdjustUniform.UBO_NAME, layers.adjust())));
            if (mesh == null) gpu.draw(draw);
            else gpu.drawIndexed(new SceneIndexedDraw(draw, mesh));
        } catch (RuntimeException failure) {
            LOGGER.debug("While baking the GUI background for the ModernUI layer", failure);
            return false;
        }
        background.publish(baked);
        return true;
    }

    private SceneGpuTexture bakeTarget(SceneGpuContext gpu, int width, int height) {
        if (backgroundBake != null && bakeOwner == gpu
                && backgroundBakeWidth == width && backgroundBakeHeight == height) {
            return backgroundBake;
        }
        if (backgroundBake != null && bakeOwner == gpu) {
            // Keep the previous target alive for one more frame: a UI recording may still sample it.
            retiredBakes.add(backgroundBake);
            if (retiredBakes.size() > 2) {
                gpu.release(retiredBakes.removeFirst());
            }
        } else if (bakeOwner != null && bakeOwner != gpu) {
            retiredBakes.clear();
        }
        backgroundBake = null;
        bakeOwner = gpu;
        backgroundBakeWidth = width;
        backgroundBakeHeight = height;
        try {
            backgroundBake = gpu.createNativeRenderTarget("MusicHud GUI background bake",
                    width, height, SceneTextureFormat.RGBA8);
            return backgroundBake;
        } catch (RuntimeException failure) {
            LOGGER.debug("While creating the GUI background bake target", failure);
            backgroundBake = null;
            return null;
        }
    }

    private static Corners scaleCorners(Corners corners, float scale) {
        return new Corners(corners.topLeft() * scale, corners.topRight() * scale,
                corners.bottomRight() * scale, corners.bottomLeft() * scale);
    }

    private record BackgroundBakeUniform(float width, float height, Corners corners, float alpha)
            implements SceneUniform {
        private static final String UBO_NAME = "MHBackgroundBake";
        private static final int UBO_SIZE = Std140Sizes.calc()
                .putVec4().putVec4().get();

        @Override
        public String getUBOName() {
            return UBO_NAME;
        }

        @Override
        public int getUBOSize() {
            return UBO_SIZE;
        }

        @Override
        public void write(Std140Writer writer) {
            writer.putVec4(width, height, corners.max(), alpha);
            writer.putVec4(corners.topLeft(), corners.topRight(), corners.bottomRight(), corners.bottomLeft());
        }
    }

    private static SceneCoverLayers.CoverUniform createCoverUniform(
            SceneCapture.Region plane, SceneCapture.Region region, float time,
            SceneGpuTexture cover, float layerOpacity, float audioScale) {
        float rotationSpeed = (float) Math.toRadians(
                FluidBackgroundSettings.COVER_ROTATION_SPEED_DEGREES_PER_SECOND);
        float driftSpeed = FluidBackgroundSettings.COVER_DRIFT_SPEED;
        float driftX = coverDriftX(FluidBackgroundSettings.COVER_DRIFT_X,
                time, rotationSpeed, driftSpeed, 1f);
        float driftY = coverDriftY(FluidBackgroundSettings.COVER_DRIFT_Y,
                time, rotationSpeed, driftSpeed, 1f);
        float orbitAngle = rotationSpeed
                * SceneCoverLayers.THIRD_LAYER_ORBIT_SPEED_RATIO * time;
        float orbitCenterX = coverDriftX(
                FluidBackgroundSettings.COVER_ORBIT_DRIFT_X,
                time, rotationSpeed, driftSpeed, ORBIT_DRIFT_FREQ_SCALE);
        float orbitCenterY = coverDriftY(
                FluidBackgroundSettings.COVER_ORBIT_DRIFT_Y,
                time, rotationSpeed, driftSpeed, ORBIT_DRIFT_FREQ_SCALE);
        float thirdCenterX = orbitCenterX + (float) Math.cos(orbitAngle)
                * SceneCoverLayers.THIRD_LAYER_ORBIT_RADIUS;
        float thirdCenterY = orbitCenterY + (float) Math.sin(orbitAngle)
                * SceneCoverLayers.THIRD_LAYER_ORBIT_RADIUS;
        return SceneCoverLayers.CoverUniform.create(
                rotationSpeed,
                layerOpacity,
                time,
                driftX,
                driftY,
                thirdCenterX,
                thirdCenterY,
                plane,
                region,
                cover.width(),
                cover.height(),
                audioScale);
    }

    private static int coverTargetLongEdge(SceneCapture.Region region) {
        float shortEdge = Math.min(region.width(), region.height());
        return Math.clamp((int) Math.ceil(shortEdge * FluidBackgroundSettings.COVER_TARGET_LONG_EDGE_SCALE),
                FluidBackgroundSettings.COVER_TARGET_MIN_LONG_EDGE,
                FluidBackgroundSettings.COVER_TARGET_MAX_LONG_EDGE);
    }

    private static float coverDriftX(float amplitude, float time, float rotationSpeed,
                                     float driftSpeed, float frequencyScale) {
        float t = time * rotationSpeed * driftSpeed * frequencyScale;
        return amplitude * (0.65f * (float) Math.sin(t * DRIFT_FREQ_X1 + 0.7f)
                + 0.35f * (float) Math.sin(t * DRIFT_FREQ_X2 + 2.1f));
    }

    private static float coverDriftY(float amplitude, float time, float rotationSpeed,
                                     float driftSpeed, float frequencyScale) {
        float t = time * rotationSpeed * driftSpeed * frequencyScale;
        return amplitude * (0.65f * (float) Math.sin(t * DRIFT_FREQ_Y1 + 1.9f)
                + 0.35f * (float) Math.sin(t * DRIFT_FREQ_Y2 + 4.3f));
    }

    private @Nullable ResolvedCover resolveCoverImages() {
        try {
            BackgroundState backgroundState = BackgroundState.getInstance();
            if (frameResolver.usesOverrides()) {
                BackgroundData override = backgroundState.getOverrides().getTop();
                if (hasImage(override)) {
                    return new ResolvedCover(BlazeSceneCoverSources.of(override.image()),
                            backgroundState.getEffectiveBackgroundChangeTimeMillis());
                }
            }
            Transitionable<BackgroundData> transition = backgroundState.getTransition();
            BackgroundData mixed = transition.getMixed();
            long changedAt = frameResolver.usesOverrides()
                    ? backgroundState.getEffectiveBackgroundChangeTimeMillis()
                    : backgroundState.getBaseEffectiveChangeTimeMillis();
            return new ResolvedCover(hasImage(mixed)
                    ? BlazeSceneCoverSources.of(mixed.image()) : null, changedAt);
        } catch (RuntimeException failure) {
            LOGGER.debug("While resolving the background cover image", failure);
            return null;
        }
    }

    private static boolean hasImage(@Nullable BackgroundData data) {
        return data != null && data.image() != null
                && (data.image().current != null || data.image().original != null);
    }

    private static @Nullable SceneCapture.Region captureRegion(SceneRenderContext context, SceneStyle style,                                                                SceneGpuContext.MainColorSource source) {
        SceneStyle.AbsolutePosition center = style.calcAbsoluteCenterPosition(context);
        float scale = source.guiScale();
        float width = style.getWidth() * scale;
        float height = style.getHeight() * scale;
        if (width <= 0f || height <= 0f) return null;
        float left = (center.x() - style.getWidth() / 2f) * scale;
        float top = (center.y() - style.getHeight() / 2f) * scale;
        return new SceneCapture.Region(left, top, width, height);
    }

    /** The fluid field is anchored to the HUD root, so every background box samples its own crop. */
    private SceneCapture.Region planeRegion(SceneRenderContext context,
                                            SceneGpuContext.MainColorSource source,
                                            SceneCapture.Region fallback) {
        SceneStyle style = planeStyle;
        if (style == null || style.getWidth() <= 0 || style.getHeight() <= 0) {
            return fallback;
        }
        SceneCapture.Region region = captureRegion(context, style, source);
        return region == null ? fallback : region;
    }

    private static @Nullable CapturePlan capturePlan(SceneCapture.Region hudRegion,
                                                      SceneGpuContext.MainColorSource source,
                                                      int blurRadius) {
        if (hudRegion == null) return null;
        float padding = blurRadius > 0 ? blurRadius + 2f : 0f;
        float left = hudRegion.left();
        float top = hudRegion.top();
        float right = left + hudRegion.width();
        float bottom = top + hudRegion.height();

        float captureLeft = Math.max(0f, left - padding);
        float captureTop = Math.max(0f, top - padding);
        float captureRight = Math.min(source.width(), right + padding);
        float captureBottom = Math.min(source.height(), bottom + padding);
        if (captureRight - captureLeft < 1f || captureBottom - captureTop < 1f) {
            return null;
        }

        SceneCapture.Region captureRegion = new SceneCapture.Region(
                captureLeft, captureTop, captureRight - captureLeft, captureBottom - captureTop);
        float captureWidth = captureRegion.width();
        float captureHeight = captureRegion.height();
        float u0 = (left - captureLeft) / captureWidth;
        float v0 = (top - captureTop) / captureHeight;
        float u1 = (right - captureLeft) / captureWidth;
        float v1 = (bottom - captureTop) / captureHeight;
        int targetWidth = Math.max(1, (int) Math.ceil(hudRegion.width()));
        int targetHeight = Math.max(1, (int) Math.ceil(hudRegion.height()));
        boolean needsCrop = Math.abs(captureWidth - hudRegion.width()) > 0.01f
                || Math.abs(captureHeight - hudRegion.height()) > 0.01f
                || Math.abs(captureLeft - left) > 0.01f
                || Math.abs(captureTop - top) > 0.01f;
        return new CapturePlan(captureRegion, u0, v0, u1, v1,
                targetWidth, targetHeight, needsCrop, captureDownscale(blurRadius));
    }

    /**
     * Keeps sigma at three capture pixels or more, rounded down to a power of two:
     * {@code sigma = blurRadius / (3 * downscale) >= 3  =>  downscale <= blurRadius / 9}.
     */
    private static int captureDownscale(int blurRadius) {
        int affordable = Math.max(1, blurRadius / 9);
        if (affordable >= 16) return 16;
        if (affordable >= 8) return 8;
        if (affordable >= 4) return 4;
        if (affordable >= 2) return 2;
        return 1;
    }

    private static int downscaled(int pixels, int downscale) {
        return Math.max(1, (pixels + downscale - 1) / downscale);
    }

    private void renderSolidFallback(SceneRenderContext context, SceneStyle style) {
        if (style == null || style.getAlpha() <= EPSILON) return;
        float overlay = effectiveBlackOverlay();
        if (overlay <= EPSILON) return;
        context.submit(this, new SceneElementRenderState(
                SceneRenderPipelines.SOLID_BACKGROUND,
                SceneTextureSetup.NONE,
                context.currentPose(),
                style,
                style,
                new SolidBackgroundUniform(0f, 0f, 0f, overlay)
        ));
        context.nextStratum();
    }

    private record SolidBackgroundUniform(float red, float green, float blue, float alpha)
            implements SceneUniform {
        private static final String UBO_NAME = "MHSolidColor";
        private static final int UBO_SIZE = Std140Sizes.calc().putVec4().get();

        @Override
        public String getUBOName() {
            return UBO_NAME;
        }

        @Override
        public int getUBOSize() {
            return UBO_SIZE;
        }

        @Override
        public void write(Std140Writer writer) {
            writer.putVec4(red, green, blue, alpha);
        }
    }

    private record BackgroundAdjustUniform(float brightness, boolean hasFluid, float blackOverlay,
                                           boolean hasScene, float opacity, float vividness, float gate,
                                           boolean flipY)
            implements SceneUniform {
        private static final String UBO_NAME = "MHBackgroundAdjust";
        private static final int UBO_SIZE = Std140Sizes.calc()
                .putVec4().putVec4().putVec4().get();

        @Override
        public String getUBOName() {
            return UBO_NAME;
        }

        @Override
        public int getUBOSize() {
            return UBO_SIZE;
        }

        @Override
        public void write(Std140Writer writer) {
            writer.putVec4(FluidBackgroundSettings.BACKGROUND_NATURAL_SATURATION,
                    FluidBackgroundSettings.HIGHLIGHT_DARKENING, FluidBackgroundSettings.HIGHLIGHT_KNEE,
                    FluidBackgroundSettings.HIGHLIGHT_FULL);
            writer.putVec4(brightness, hasFluid ? 1f : 0f, blackOverlay, hasScene ? 1f : 0f);
            writer.putVec4(opacity, vividness, gate, flipY ? 1f : 0f);
        }
    }

    private record ResolvedCover(SceneCoverSource source, long changedAtMillis) {
    }

    private record CapturePlan(SceneCapture.Region captureRegion,
                               float u0, float v0, float u1, float v1,
                               int targetWidth, int targetHeight,
                               boolean needsCrop, int downscale) {
    }
}
