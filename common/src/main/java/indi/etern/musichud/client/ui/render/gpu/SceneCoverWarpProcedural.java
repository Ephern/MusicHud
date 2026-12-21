package indi.etern.musichud.client.ui.render.gpu;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.render.warp.ProceduralWarpCoverage;
import indi.etern.musichud.client.ui.render.warp.ProceduralWarpCycle;
import indi.etern.musichud.client.ui.render.warp.ProceduralWarpTargets;
import indi.etern.musichud.client.ui.render.warp.ProceduralWarpTiming;
import indi.etern.musichud.client.ui.render.warp.WarpMesh;
import indi.etern.musichud.client.ui.render.warp.WarpMeshEvaluator;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ThreadLocalRandom;

public final class SceneCoverWarpProcedural implements AutoCloseable {
    private static final Logger LOGGER = MusicHud.getLogger(SceneCoverWarpProcedural.class);

    private SceneGpuContext owner;
    private SceneMesh mesh;
    private ProceduralWarpTargets.Target currentTarget;
    /** Prefetched next-cycle target, built off the render thread. */
    private volatile ProceduralWarpTargets.Target preparedTarget;
    private volatile boolean targetRequestInFlight;
    private float startTime = Float.NaN;
    private long cycleIndex;
    /** Bumped whenever the expected mesh changes, so stale worker results are dropped. */
    private long generation;
    private volatile PreparedMesh prepared;
    private boolean closed;

    private record PreparedMesh(long generation, short[] indices, ByteBuffer vertices) {}

    /** Both GUI and HUD use the same resident mesh until the next cycle. */
    public record Frame(SceneMesh indexed, float gate) {}

    public @Nullable Frame prepare(SceneGpuContext gpu, float time) {
        if (closed) return null;
        try {
            if (owner != gpu) {
                reset();
                owner = gpu;
            }
            ensureCycle(time);
            PreparedMesh ready = prepared;
            if (ready != null) {
                prepared = null;
                if (ready.generation() == generation) {
                    if (mesh == null || mesh.indexCount() != ready.indices().length) {
                        releaseMesh();
                        mesh = gpu.createMesh("Procedural cover warp mesh",
                                ready.vertices().remaining(), ready.indices());
                    }
                    gpu.updateMesh(mesh, ready.vertices());
                }
            }
            if (mesh == null) return null;
            float gate = ProceduralWarpTiming.envelope(ProceduralWarpCycle.phase(time, startTime));
            return new Frame(mesh, gate);
        } catch (RuntimeException failure) {
            LOGGER.debug("While preparing the procedural cover warp", failure);
            reset();
            return null;
        }
    }

    private void ensureCycle(float time) {
        if (Float.isNaN(startTime)) {
            startTime = time;
            currentTarget = ProceduralWarpTargets.defaultTarget();
            cycleIndex = ProceduralWarpCycle.index(time, startTime);
            requestTarget();
            requestMesh(currentTarget);
            return;
        }
        long index = ProceduralWarpCycle.index(time, startTime);
        if (index != cycleIndex) {
            // Fitting the next preset costs a full set of mesh evaluations, so it is prefetched
            // one cycle ahead.
            ProceduralWarpTargets.Target next = preparedTarget;
            preparedTarget = null;
            currentTarget = next != null ? next : ProceduralWarpTargets.defaultTarget();
            cycleIndex = index;
            requestTarget();
            requestMesh(currentTarget);
        }
    }

    /** Builds the next cycle's preset off the render thread; a late result just costs one cycle. */
    private void requestTarget() {
        if (targetRequestInFlight) return;
        targetRequestInFlight = true;
        try {
            MusicHud.EXECUTOR.execute(() -> {
                try {
                    preparedTarget = ProceduralWarpTargets.randomTarget(ThreadLocalRandom.current());
                } catch (RuntimeException | LinkageError failure) {
                    LOGGER.debug("While building the next procedural cover warp target", failure);
                } finally {
                    targetRequestInFlight = false;
                }
            });
        } catch (RuntimeException rejected) {
            targetRequestInFlight = false;
            LOGGER.debug("Could not queue the next procedural cover warp target", rejected);
        }
    }

    /** Evaluates the target mesh off the render thread and publishes it for upload. */
    private void requestMesh(ProceduralWarpTargets.Target request) {
        if (request == null) return;
        long requestGeneration = ++generation;
        try {
            MusicHud.EXECUTOR.execute(() -> {
                try {
                    WarpMesh evaluated = WarpMeshEvaluator.evaluate(request.offsets(), request.gridSize(),
                            request.interpolation(), WarpMesh.DEFAULT_RESOLUTION, request.zoom());
                    WarpMesh covered = ProceduralWarpCoverage.ensureCoverage(evaluated);
                    float[] positions = covered.positions();
                    float[] uv = covered.uv();
                    ByteBuffer vertices = ByteBuffer.allocateDirect(positions.length / 2 * 20)
                            .order(ByteOrder.nativeOrder());
                    for (int i = 0; i < uv.length; i += 2) {
                        // Position carries the undeformed canvas uv, UV0 the coverage-expanded target.
                        vertices.putFloat(uv[i]).putFloat(uv[i + 1]).putFloat(0f)
                                .putFloat(positions[i]).putFloat(positions[i + 1]);
                    }
                    vertices.flip();
                    prepared = new PreparedMesh(requestGeneration, covered.indices(), vertices);
                } catch (RuntimeException | LinkageError failure) {
                    LOGGER.debug("While building the procedural cover warp mesh", failure);
                }
            });
        } catch (RuntimeException rejected) {
            // Executor is shutting down: keep the previous mesh (or the un-warped cover).
            LOGGER.debug("Could not queue the procedural cover warp mesh build", rejected);
        }
    }

    private void releaseMesh() {
        if (mesh != null && owner != null) {
            // HUD submission can outlive this renderer until vanilla executes its GUI draws.
            SceneGpuContext previousOwner = owner;
            SceneMesh previousMesh = mesh;
            SceneRetirement.retire(() -> previousOwner.release(previousMesh));
        }
        mesh = null;
    }

    public void reset() {
        if (closed) return;
        // Invalidate any in-flight worker result before dropping the GL objects.
        generation++;
        prepared = null;
        releaseMesh();
        owner = null;
        currentTarget = null;
        preparedTarget = null;
        startTime = Float.NaN;
    }

    @Override
    public void close() {
        if (closed) return;
        reset();
        closed = true;
    }
}
