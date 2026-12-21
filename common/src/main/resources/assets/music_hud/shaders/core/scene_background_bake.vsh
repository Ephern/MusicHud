#version 330
#extension GL_ARB_separate_shader_objects : require

#include <music_hud:background_warp.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;

layout(location = 0) out vec2 texCoord;
layout(location = 1) out vec2 fluidUV;

void main() {
    vec2 target = warpPosition(Position.xy, UV0);
    bool mirror = u_Mix.w > 0.5;
    texCoord = mirror ? vec2(target.x, 1.0 - target.y) : target;
    fluidUV = mirror ? vec2(Position.x, 1.0 - Position.y) : Position.xy;
    gl_Position = vec4(target * 2.0 - 1.0, 0.0, 1.0);
}
