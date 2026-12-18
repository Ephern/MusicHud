#version 330
#extension GL_ARB_separate_shader_objects : require

// u_Style: (halfWidth, halfHeight, cornerRadius, alpha)
// u_Radii: (topLeft, topRight, bottomRight, bottomLeft)
layout(std140) uniform MHPosition {
    mat4 u_Translation;
    vec4 u_Style;
    vec4 u_Radii;
};

// +y points down, so a negative y is the top edge.
float cornerRadius(vec2 position) {
    bool left = position.x < 0.0;
    bool top = position.y < 0.0;
    return top ? (left ? u_Radii.x : u_Radii.y) : (left ? u_Radii.w : u_Radii.z);
}

float roundedRectSDF(vec2 position, vec2 halfSize) {
    float r = cornerRadius(position);
    vec2 d = abs(position) - halfSize + r;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

layout(std140) uniform MHSolidColor {
    vec4 u_Color;
};

layout(location = 0) in vec2 f_Position;
layout(location = 1) in vec4 f_Color;

layout(location = 0) out vec4 fragColor;

float aastep(float x) {
    vec2 grad = vec2(dFdx(x), dFdy(x));
    float afwidth = 0.7 * length(grad);
    return smoothstep(-afwidth, afwidth, x);
}

void main() {
    vec2 halfSize = u_Style.xy;

    float dis = roundedRectSDF(f_Position, halfSize);
    float mask = 1.0 - aastep(dis);

    fragColor = vec4(u_Color.rgb, u_Color.a * mask * u_Style.w);
}
