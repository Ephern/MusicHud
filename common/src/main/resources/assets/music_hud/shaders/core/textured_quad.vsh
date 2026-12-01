#version 150

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;

out vec2 texCoord;
out vec4 v_Color;

void main() {
    texCoord = UV0;
    v_Color = Color;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
