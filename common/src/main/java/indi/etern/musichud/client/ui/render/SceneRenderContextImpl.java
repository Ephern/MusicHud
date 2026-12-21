package indi.etern.musichud.client.ui.render;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.gpu.SceneSampling;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.GpuTextureViewRef;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.HudMeshBinding;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.SceneSamplers;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.SceneTextureAdapters;
import indi.etern.musichud.client.ui.render.gpu.blaze3d.VanillaScenePipeline;
import indi.etern.musichud.client.ui.render.pipeline.*;
import indi.etern.musichud.client.ui.render.text.GradientSpec;
import indi.etern.musichud.client.ui.render.text.GradientTextRenderer;
import indi.etern.musichud.client.ui.render.text.GradientTextRenderState;
import indi.etern.musichud.client.ui.render.text.TextEdgeFade;
import indi.etern.musichud.client.utils.ui.UniformDataUtils;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

import java.nio.ByteBuffer;
import java.util.*;

public class SceneRenderContextImpl implements SceneRenderContext {
    private static final Logger LOGGER = MusicHud.getLogger(SceneRenderContextImpl.class);
    private static final RenderStateUtil UNIFORM_WRITER = new RenderStateUtil();
    @Getter
    private static SceneRenderContext current;

    private final Map<RenderLayer, Map<CacheKey, DynamicGpuDataStorage<UniformAdapter>>> storageMap =
            new IdentityHashMap<>();
    private final Map<RenderLayer, Map<CacheKey, LastWritten>> lastWrittenUniforms =
            new IdentityHashMap<>();
    private final Map<SceneUniform, Boolean> dirtyUniforms = new IdentityHashMap<>();
    private final Set<DynamicGpuDataStorage<UniformAdapter>> writtenStorages =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private final List<ElementRecord> elements = new ArrayList<>();
    private final Map<RenderPipeline, GuiPipeline> guiPipelines = new IdentityHashMap<>();
    private final Map<TextureSetup, Map<String, GpuBufferSlice>> elementSlices = new IdentityHashMap<>();
    private final Map<TextureSetup, HudMeshBinding> hudMeshes = new IdentityHashMap<>();
    private DynamicGpuDataStorage<UniformAdapter> hudTransforms;
    private final Map<String, GpuBufferSlice> defaultSlices = new HashMap<>();

    private final Deque<ScreenRectangle> scissorStack = new ArrayDeque<>();

    private SceneGraphics graphics;
    private @Nullable RenderPass defaultBoundPass;
    private final Set<RenderPipeline> warnedPipelines = Collections.newSetFromMap(new IdentityHashMap<>());
    private long frameTimeMillis;
    private long frameTimeNanos;

    public SceneRenderContextImpl() {
        current = this;
    }

    @Override
    public void beginFrame(SceneGraphics graphics) {
        elements.clear();
        scissorStack.clear();
        this.graphics = graphics;
        defaultBoundPass = null;
        warnedPipelines.clear();
        frameTimeMillis = System.currentTimeMillis();
        frameTimeNanos = System.nanoTime();
    }

    @Override
    public void endFrame() {
        RenderStats.endTextFrame();
        if (!elements.isEmpty()) {
            long startNanos = System.nanoTime();
            prepareUniforms();
            RenderStats.addUniformNanos(System.nanoTime() - startNanos);
        }
        // The rings are rotated once per frame even when nothing was recorded: the next pass writes
        // into the slot this rotation frees.
        RenderRuntime.getInstance().endSceneFrame();
    }

    @Override
    public void endGuiFrame() {
        elements.clear();
        elementSlices.clear();
        hudMeshes.clear();
        defaultSlices.clear();
        scissorStack.clear();
        defaultBoundPass = null;
        warnedPipelines.clear();
        for (DynamicGpuDataStorage<UniformAdapter> storage : writtenStorages) {
            storage.endFrame();
        }
        writtenStorages.clear();
        RenderRuntime.getInstance().processPendingGpuRecreate();
    }

    public boolean ownsState(@Nullable GuiRenderState state) {
        if (state == null) return false;
        Minecraft minecraft = Minecraft.getInstance();
        //noinspection ConstantValue
        if (minecraft == null || minecraft.gameRenderer == null) return false;
        return state == minecraft.gameRenderer.gameRenderState().guiRenderState;
    }

    @Override
    public long frameTimeMillis() {
        return frameTimeMillis;
    }

    @Override
    public long frameTimeNanos() {
        return frameTimeNanos;
    }

    @Override
    public SceneGraphics graphics() {
        return graphics;
    }

    @Override
    public void submit(RenderLayer owner, SceneElementRenderState state) {
        Objects.requireNonNull(owner, "owner");
        if (isFullyClipped()) return;
        boolean background = state.pipeline() == SceneRenderPipelines.FLUID_BACKGROUND;
        TextureSetup textureSetup = toVanillaTextureSetup(state.textureSetup(), owner, SceneSampling.LINEAR);
        Map<String, GpuBufferSlice> slices = new HashMap<>();
        elementSlices.put(textureSetup, slices);
        if (background && state.mesh() != null) {
            hudMeshes.put(textureSetup, HudMeshBinding.capture(state.mesh()));
        }
        SceneGuiElementRenderState element = new SceneGuiElementRenderState(
                guiPipeline(state.pipeline()),
                textureSetup,
                state.pose(),
                state.width(),
                state.height(),
                state.bounds(),
                currentScissor(),
                background ? () -> writeHudTransform(slices, state, 0f) : null
        );
        UNIFORM_WRITER.submitGuiElementRenderState(((VanillaSceneGraphics) graphics).vanilla(), element);
        elements.add(new ElementRecord(owner, state.pipeline(), textureSetup, state.uniforms()));
    }

    @Override
    public void submitTexturedQuad(RenderLayer owner, SceneTextureRef texture, Matrix3x2f pose,
                                   float x0, float y0, float x1, float y1,
                                   float u0, float v0, float u1, float v1, int color) {
        Objects.requireNonNull(owner, "owner");
        if (isFullyClipped()) return;
        if (texture == null || pose == null) return;
        ScreenRectangle bounds = UniformDataUtils.getBounds(x0, y0, x1, y1, pose);
        if (bounds == null) return;
        SceneSampling sampling = texture instanceof GpuTextureViewRef ref
                ? ref.sampling() : SceneSampling.LINEAR;
        TextureSetup textureSetup = toVanillaTextureSetup(
                SceneTextureSetup.single(texture), owner, sampling);
        // No uniforms: UVs and tint travel in the vertices, so several quads of one owner cannot
        // overwrite each other through the per-TextureSetup uniform cache.
        SceneTexturedQuadRenderState element = new SceneTexturedQuadRenderState(
                guiPipeline(SceneRenderPipelines.TEXTURED_QUAD),
                textureSetup, new Matrix3x2f(pose), x0, y0, x1, y1, u0, v0, u1, v1, color,
                bounds, currentScissor());
        UNIFORM_WRITER.submitGuiElementRenderState(((VanillaSceneGraphics) graphics).vanilla(), element);
    }

    private GuiPipeline guiPipeline(ScenePipeline pipeline) {
        RenderPipeline vanilla = ((VanillaScenePipeline) pipeline).renderPipeline();
        return guiPipelines.computeIfAbsent(vanilla, p -> GuiPipeline.of(() -> p));
    }

    /** Breaks GUI batching between render layers. */
    private final Map<RenderLayer, GpuTextureView> discriminatorViews =
            new IdentityHashMap<>();
    private int discriminatorSerial;

    private GpuTextureView discriminatorView(RenderLayer owner) {
        return discriminatorViews.computeIfAbsent(owner, layer -> {
            String type = layer.getClass().getSimpleName();
            if (type.isEmpty()) {
                type = layer.getClass().getName();
            }
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(
                    "music_hud_element_" + type + "_" + discriminatorSerial++,
                    GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
            return device.createTextureView(texture);
        });
    }

    public @Nullable HudMeshBinding hudMesh(TextureSetup setup) {
        return hudMeshes.get(setup);
    }

    // Called by buildVertices during vanilla prepare, before the render pass is opened.
    @SuppressWarnings("resource")
    private void writeHudTransform(Map<String, GpuBufferSlice> slices, SceneElementRenderState state, float z) {
        if (hudTransforms == null) {
            hudTransforms = new DynamicGpuDataStorageMapped<>(
                    HudTransform.NAME, HudTransform.SIZE, GpuBuffer.USAGE_UNIFORM, 256);
        }
        Matrix3x2f pose = state.pose();
        HudTransform transform = new HudTransform(pose.m00(), pose.m10(), pose.m20(), z,
                pose.m01(), pose.m11(), pose.m21());
        slices.put(HudTransform.NAME, hudTransforms.writeData(new UniformAdapter(transform)));
        writtenStorages.add(hudTransforms);
    }

    private record HudTransform(float xx, float xy, float tx, float z, float yx, float yy, float ty)
            implements SceneUniform {
        static final String NAME = "MHHudTransform";
        static final int SIZE = Std140Sizes.calc().putVec4().putVec4().get();

        @Override public String getUBOName() { return NAME; }
        @Override public int getUBOSize() { return SIZE; }

        @Override
        public void write(Std140Writer writer) {
            writer.putVec4(xx, xy, tx, z);
            writer.putVec4(yx, yy, ty, 0f);
        }
    }

    private TextureSetup toVanillaTextureSetup(SceneTextureSetup setup, RenderLayer owner,
                                               SceneSampling sampling) {
        GpuTextureView primary = setup.primary() == null ? null : SceneTextureAdapters.view(setup.primary());
        GpuTextureView secondary = setup.secondary() == null ? null : SceneTextureAdapters.view(setup.secondary());
        GpuSampler sampler = sampling == SceneSampling.NEAREST
                ? SceneSamplers.nearestClamp()
                : SceneSamplers.linearClamp();
        return new TextureSetup(primary, secondary, discriminatorView(owner),
                sampler, sampler, sampler);
    }

    @SuppressWarnings("resource")
    public void prepareUniforms() {
        // Slices come from a ring buffer that rotates once per frame, so a slice cached by an earlier
        // pass may already hold other data: only dedupe within this pass.
        lastWrittenUniforms.clear();
        dirtyUniforms.clear();
        for (ElementRecord element : elements) {
            if (element.uniforms == null) continue;
            Map<String, GpuBufferSlice> slices = elementSlices.get(element.textureSetup);
            Map<CacheKey, LastWritten> ownerCache = lastWrittenUniforms.computeIfAbsent(
                    element.owner, key -> new HashMap<>());
            for (SceneUniform uniform : element.uniforms) {
                CacheKey cacheKey = new CacheKey(element.pipeline, uniform.getUBOName());
                Boolean dirty = dirtyUniforms.get(uniform);
                if (dirty == null) {
                    DirtyFlag flag = new DirtyFlag();
                    uniform.checkDirty(flag);
                    dirty = flag.dirty;
                    dirtyUniforms.put(uniform, dirty);
                }
                GpuBufferSlice slice;
                LastWritten last = ownerCache.get(cacheKey);
                //noinspection resource
                if (!dirty && last != null && last.uniform == uniform
                        && last.slice != null && !last.slice.buffer().isClosed()) {
                    slice = last.slice;
                } else {
                    DynamicGpuDataStorage<UniformAdapter> storage = storageMap
                            .computeIfAbsent(element.owner, key -> new HashMap<>())
                            .computeIfAbsent(cacheKey,
                                    key -> new DynamicGpuDataStorageMapped<>(
                                            uniform.getUBOName(), uniform.getUBOSize(), GpuBuffer.USAGE_UNIFORM, 256));
                    slice = storage.writeData(new UniformAdapter(uniform));
                    writtenStorages.add(storage);
                }
                ownerCache.put(cacheKey, new LastWritten(uniform, slice));
                if (slices != null) {
                    slices.put(uniform.getUBOName(), slice);
                }
                defaultSlices.put(uniform.getUBOName(), slice);
            }
        }
    }

    /** Falls back to the per-name defaults for draws whose element was not recorded this frame. */
    public void bindDrawUniforms(@Nullable RenderPass pass, @Nullable TextureSetup textureSetup,
                                 @Nullable RenderPipeline pipeline) {
        if (pass == null) return;
        Map<String, GpuBufferSlice> slices = textureSetup == null ? null : elementSlices.get(textureSetup);
        if (slices != null && !slices.isEmpty()) {
            for (Map.Entry<String, GpuBufferSlice> entry : slices.entrySet()) {
                pass.setUniform(entry.getKey(), entry.getValue());
            }
            return;
        }
        if (!SceneRenderPipelines.usesSceneUniforms(pipeline)) return;
        if (defaultBoundPass != pass) {
            defaultBoundPass = pass;
            for (Map.Entry<String, GpuBufferSlice> entry : defaultSlices.entrySet()) {
                pass.setUniform(entry.getKey(), entry.getValue());
            }
        }
        if (warnedPipelines.add(pipeline)) {
            LOGGER.warn("Scene pipeline {} drew without per-element uniforms (per-pass defaults: {});"
                            + " the frame state was probably cleared by another GUI renderer",
                    pipeline.getLocation(), defaultSlices.size(),
                    new IllegalStateException("No per-element scene uniforms for this draw"));
        }
    }

    @Override
    public @NotNull Matrix3x2f currentPose() {
        return new Matrix3x2f(graphics.pose());
    }

    @Override
    public Transforming transform() {
        return Transforming.on(graphics.pose());
    }

    @Override
    public void nextStratum() {
        graphics.nextStratum();
    }

    @Override
    public int guiWidth() {
        return graphics.guiWidth();
    }

    @Override
    public int guiHeight() {
        return graphics.guiHeight();
    }

    @Override
    public void pushScissor(int fromX, int fromY, int toX, int toY) {
        // Custom states bypass the vanilla scissor stack. Intersect in GUI space after applying the pose.
        ScreenRectangle rectangle = new ScreenRectangle(fromX, fromY, toX - fromX, toY - fromY)
                .transformAxisAligned(graphics.pose());
        ScreenRectangle parent = scissorStack.peek();
        if (parent == null) {
            parent = new ScreenRectangle(0, 0, guiWidth(), guiHeight());
        }
        ScreenRectangle intersection = parent.intersection(rectangle);
        scissorStack.push(intersection == null ? ScreenRectangle.empty() : intersection);
        graphics.pushScissor(fromX, fromY, toX, toY);
    }

    @Override
    public void popScissor() {
        if (!scissorStack.isEmpty()) {
            scissorStack.pop();
        }
        graphics.popScissor();
    }

    @Nullable
    public ScreenRectangle currentScissor() {
        return scissorStack.peek();
    }

    private boolean isFullyClipped() {
        ScreenRectangle clip = currentScissor();
        return clip != null && (clip.width() <= 0 || clip.height() <= 0);
    }

    @Override
    public void drawString(Font font, String text, int x, int y, int color, boolean dropShadow) {
        if (isFullyClipped()) return;
        if (dropShadow) {
            long textStartNanos = System.nanoTime();
            try {
                graphics.drawString(font, text, x, y, color, dropShadow);
            } finally {
                RenderStats.addTextNanos(System.nanoTime() - textStartNanos);
            }
            return;
        }
        drawGradientString(font, text, x, y, GradientSpec.flat(color), 1f, TextEdgeFade.NONE);
    }

    @Override
    public void drawGradientString(Font font, String text, int x, int y, GradientSpec gradient, float alpha,
                                   TextEdgeFade fade) {
        if (font == null || text == null || text.isEmpty() || gradient == null || alpha <= 0f || isFullyClipped()) {
            return;
        }
        if (fade == null) {
            fade = TextEdgeFade.NONE;
        }
        // Text is the only per-frame work outside the background chain that can take milliseconds
        // (layout + glyph geometry), so it gets its own bucket in the phase report.
        long textStartNanos = System.nanoTime();
        try {
            List<GradientTextRenderState> states = null;
            try {
                states = GradientTextRenderer.build(font, text, x, y, gradient, alpha, fade,
                        currentScissor(), currentPose());
            } catch (Throwable t) {
                MusicHud.getLogger(SceneRenderContextImpl.class).debug("Gradient text geometry failed", t);
            }
            if (states == null || states.isEmpty()) {
                graphics.drawString(font, text, x, y, gradient.sample(0.5f, alpha), false);
                return;
            }
            for (GradientTextRenderState state : states) {
                UNIFORM_WRITER.submitGlyphRenderState(((VanillaSceneGraphics) graphics).vanilla(), state);
            }
        } finally {
            RenderStats.addTextNanos(System.nanoTime() - textStartNanos);
        }
    }

    @Override
    public void fill(int fromX, int fromY, int toX, int toY, int color) {
        if (isFullyClipped()) return;
        graphics.fill(fromX, fromY, toX, toY, color);
    }

    private record CacheKey(ScenePipeline pipeline, String uboName) {
    }

    private record LastWritten(SceneUniform uniform, GpuBufferSlice slice) {
    }

    private static final class DirtyFlag implements DirtyMarker {
        private boolean dirty;

        @Override
        public void markDirty() {
            dirty = true;
        }
    }

    private record ElementRecord(RenderLayer owner, ScenePipeline pipeline, TextureSetup textureSetup, SceneUniform[] uniforms) {
    }

    private record UniformAdapter(SceneUniform uniform) implements DynamicGpuDataStorage.DynamicGpuData {
        @Override
        public void write(@NotNull ByteBuffer byteBuffer) {
            uniform.write(byteBuffer);
        }
    }
}
