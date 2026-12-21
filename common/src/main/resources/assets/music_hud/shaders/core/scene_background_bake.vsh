#version 150

#moj_import <music_hud:background_warp.glsl>

in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
out vec2 fluidUV;

void main() {
    vec2 target = warpPosition(Position.xy, UV0);
    // On VulkanMod the offscreen bake pass mirrors its output; flip the sampled rows to compensate.
    bool mirrored = u_Mix.w > 0.5;
    fluidUV = vec2(Position.x, mirrored ? 1.0 - Position.y : Position.y);
    texCoord = vec2(target.x, mirrored ? 1.0 - target.y : target.y);
    gl_Position = vec4(target * 2.0 - 1.0, 0.0, 1.0);
}
