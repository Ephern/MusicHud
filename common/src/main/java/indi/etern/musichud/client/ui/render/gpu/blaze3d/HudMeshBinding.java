package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import indi.etern.musichud.client.ui.render.gpu.SceneMesh;

/** Capture the active vertex slot at submission, before a cycle change can rotate it. */
public record HudMeshBinding(GpuBuffer vertices, GpuBuffer indices, int indexCount) {
    public static HudMeshBinding capture(SceneMesh mesh) {
        SceneGpuMeshImpl resident = (SceneGpuMeshImpl) mesh;
        return new HudMeshBinding(resident.vertices(), resident.indices(), resident.indexCount());
    }

    /** Restore the GUI bindings even if the mesh draw fails inside the shared pass. */
    public boolean tryDraw(RenderPass pass, GpuBuffer guiVertices, GpuBuffer guiIndices,
                           IndexType guiIndexType, Runnable draw) {
        if (vertices.isClosed() || indices.isClosed()) return false;
        try {
            pass.setVertexBuffer(0, vertices.slice());
            pass.setIndexBuffer(indices, IndexType.SHORT);
            draw.run();
            return true;
        } finally {
            pass.setVertexBuffer(0, guiVertices.slice());
            pass.setIndexBuffer(guiIndices, guiIndexType);
        }
    }
}
