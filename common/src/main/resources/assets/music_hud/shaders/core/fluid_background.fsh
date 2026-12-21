#version 330
#extension GL_ARB_separate_shader_objects : require

#include <music_hud:background_composite.glsl>

// u_Style: (halfWidth, halfHeight, cornerRadius, alpha)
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

layout(location = 0) in vec2 f_Position;
layout(location = 1) in vec2 fluidUV;

layout(location = 0) out vec4 fragColor;

float aastep(float x) {
    vec2 grad = vec2(dFdx(x), dFdy(x));
    float afwidth = 0.7 * length(grad);
    return smoothstep(-afwidth, afwidth, x);
}

float ign(vec2 pixel) {
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec2 halfSize = u_Style.xy;

    vec2 uv = clamp(f_Position / (halfSize * 2.0) + 0.5, 0.0, 1.0);
    vec4 src = compositeBackground(uv, fluidUV);

    float dis = roundedRectSDF(f_Position, halfSize);
    float mask = 1.0 - aastep(dis);

    if (mask <= 0.0) discard;
    vec3 rgb = src.rgb;
    rgb += (ign(gl_FragCoord.xy) - 0.5) * (2.0 / 255.0);
    rgb = clamp(rgb, 0.0, 1.0);

    fragColor = vec4(rgb, src.a * mask * u_Style.w);
}
