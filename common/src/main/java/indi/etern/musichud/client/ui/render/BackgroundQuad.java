package indi.etern.musichud.client.ui.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/** Identity warp while the resident mesh is unavailable or only the scene is sampled. */
public final class BackgroundQuad {
    private static final VertexFormat GL_FORMAT = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Color", VertexFormatElement.COLOR)
            .add("UV0", VertexFormatElement.UV0)
            .build();

    private BackgroundQuad() {}

    public static MeshData build(boolean padColor) {
        // Legacy GL binds UV0 at location 2, VulkanMod at location 1.
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                padColor ? GL_FORMAT : DefaultVertexFormat.POSITION_TEX);
        vertex(builder, padColor, 0, 1);
        vertex(builder, padColor, 1, 1);
        vertex(builder, padColor, 1, 0);
        vertex(builder, padColor, 0, 1);
        vertex(builder, padColor, 1, 0);
        vertex(builder, padColor, 0, 0);
        return builder.buildOrThrow();
    }

    private static void vertex(BufferBuilder builder, boolean padColor, float x, float y) {
        builder.addVertex(x, y, 0);
        if (padColor) builder.setColor(-1);
        builder.setUv(x, y);
    }
}
