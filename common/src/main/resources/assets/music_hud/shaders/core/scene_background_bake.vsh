#version 150

#moj_import <music_hud:background_warp.glsl>

in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
out vec2 fluidUV;

void main() {
    fluidUV = Position.xy;
    texCoord = warpPosition(Position.xy, UV0);
    vec2 clip = texCoord * 2.0 - 1.0;
    // VulkanMod's negative-height viewport mirrors every pass output.
    if (u_Mix.w > 0.5) clip.y = -clip.y;
    gl_Position = vec4(clip, 0.0, 1.0);
}
