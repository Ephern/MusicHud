#version 330
#extension GL_ARB_separate_shader_objects : require

#include <music_hud:background_warp.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 0) out vec2 texCoord;
layout(location = 1) out vec2 fluidUV;

void main() {
    fluidUV = Position.xy;
    texCoord = warpPosition(Position.xy, UV0);
    gl_Position = vec4(texCoord * 2.0 - 1.0, 0.0, 1.0);
}
