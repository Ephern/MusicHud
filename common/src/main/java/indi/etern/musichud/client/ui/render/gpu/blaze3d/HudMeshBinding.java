package indi.etern.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import indi.etern.musichud.client.ui.render.gpu.SceneMesh;

/** Capture the active vertex slot at submission, before a cycle change can rotate it. */
public record HudMeshBinding(GpuBuffer vertices, GpuBuffer indices, int indexCount) {
    public static HudMeshBinding capture(SceneMesh mesh) {
        SceneGpuMeshImpl resident = (SceneGpuMeshImpl) mesh;
        return new HudMeshBinding(resident.vertices(), resident.indices(), resident.indexCount());
    }

    public boolean bind(RenderPass pass) {
        if (vertices.isClosed() || indices.isClosed()) return false;
        pass.setVertexBuffer(0, vertices.slice(0, vertices.size()));
        pass.setIndexBuffer(indices, IndexType.SHORT);
        return true;
    }
}
