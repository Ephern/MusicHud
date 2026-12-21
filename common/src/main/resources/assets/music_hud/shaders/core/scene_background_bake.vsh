#version 150

#moj_import <music_hud:background_warp.glsl>

in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
out vec2 fluidUV;

void main() {
    fluidUV = Position.xy;
    texCoord = warpPosition(Position.xy, UV0);
    gl_Position = vec4(texCoord * 2.0 - 1.0, 0.0, 1.0);
#ifdef MH_INVERT_VIEWPORT
    gl_Position.y = -gl_Position.y;
#endif
}
