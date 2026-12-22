#version 330
#extension GL_ARB_separate_shader_objects : require

#include <music_hud:background_composite.glsl>

// Bakes the GUI background display pass into a premultiplied texture, so the ModernUI layer can
// draw it with plain arc3d image drawing.
// u_Size: (width, height, cornerRadius, alpha) in physical pixels
// u_Radii: (topLeft, topRight, bottomRight, bottomLeft) in physical pixels
// Keep comments outside the block: VulkanMod's GLSL parser fails on them between UBO fields.
layout(std140) uniform MHBackgroundBake {
    vec4 u_Size;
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

layout(location = 1) in vec2 fluidUV;

layout(location = 0) in vec2 texCoord;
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
    vec2 halfSize = u_Size.xy * 0.5;
    vec2 position = (texCoord - 0.5) * u_Size.xy;

    vec4 src = compositeBackground(texCoord, fluidUV);

    float dis = roundedRectSDF(position, halfSize);
    float mask = 1.0 - aastep(dis);

    vec3 rgb = src.rgb;
    rgb += (ign(gl_FragCoord.xy) - 0.5) * (2.0 / 255.0);
    rgb = clamp(rgb, 0.0, 1.0);

    float a = src.a * mask * u_Size.w;
    fragColor = vec4(rgb * a, a);
}
