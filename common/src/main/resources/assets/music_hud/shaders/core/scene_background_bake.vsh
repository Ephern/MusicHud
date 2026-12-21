#version 150

#moj_import <music_hud:background_warp.glsl>

in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
out vec2 fluidUV;

void main() {
    vec2 p = warpPosition(Position.xy, UV0);
    bool flip = u_Mix.w > 0.5;
    // Offscreen mesh passes mirror their output under VulkanMod's negative-height viewport.
    texCoord = vec2(p.x, flip ? 1.0 - p.y : p.y);
    fluidUV = vec2(Position.x, flip ? 1.0 - Position.y : Position.y);
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
