#version 150

out vec2 texCoord;
out vec2 fluidUV;

void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    texCoord = p;
    fluidUV = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
#ifdef MH_INVERT_VIEWPORT
    gl_Position.y = -gl_Position.y;
#endif
}
