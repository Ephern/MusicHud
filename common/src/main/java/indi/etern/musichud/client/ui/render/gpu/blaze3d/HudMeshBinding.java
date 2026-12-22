package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import indi.etern.musichud.client.ui.render.gpu.SceneMesh;

/** Capture the active vertex slot at submission, before a cycle change can rotate it. */
public record HudMeshBinding(GpuBuffer vertices, GpuBuffer indices, int indexCount) {
    public static HudMeshBinding capture(SceneMesh mesh) {
        SceneGpuMeshImpl resident = (SceneGpuMeshImpl) mesh;
        return new HudMeshBinding(resident.vertices(), resident.indices(), resident.indexCount());
    }

    /** Restore the GUI bindings even if the mesh draw fails inside the shared pass. */
    public boolean tryDraw(RenderPass pass, GpuBuffer guiVertices, GpuBuffer guiIndices,
                           VertexFormat.IndexType guiIndexType, int instances, Runnable draw) {
        if (vertices.isClosed() || indices.isClosed()) return false;
        boolean vulkanMod = Blaze3dBackends.isVulkanModDevice(RenderSystem.getDevice());
        try {
            pass.setVertexBuffer(0, vertices);
            pass.setIndexBuffer(indices, VertexFormat.IndexType.SHORT);
            if (vulkanMod) {
                // VulkanMod converts GUI quad indices to vertex counts. Our mesh already has explicit indices.
                pass.drawIndexed(0, 0, indexCount, instances);
            } else {
                draw.run();
            }
            return true;
        } finally {
            pass.setVertexBuffer(0, guiVertices);
            // VulkanMod skips the vanilla GUI index bind and selects automatic indices only for null.
            //noinspection DataFlowIssue
            pass.setIndexBuffer(vulkanMod ? null : guiIndices, guiIndexType);
        }
    }
}
