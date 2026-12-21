#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 v_Color;
layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texture(Sampler0, texCoord) * v_Color;
}
