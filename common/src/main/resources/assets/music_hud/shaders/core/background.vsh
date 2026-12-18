#version 150

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

// u_Style: (halfWidth, halfHeight, cornerRadius, alpha)
layout(std140) uniform MHPosition {
    mat4 u_Translation;
    vec4 u_Style;
    vec4 u_Radii;
};

in vec3 Position;

out vec2 f_Position;

void main() {
    f_Position = Position.xy;
    vec4 localPos = u_Translation * vec4(Position, 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(localPos.xy, Position.z, 1.0);
}
