#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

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

// u_Dynamic1: (timestamp, playedProgress, switchProgress)
layout(std140) uniform MHDynamicStatus {
    vec4 u_Dynamic1;
};

layout(location = 0) in vec2 f_Position;
layout(location = 1) in vec4 f_Color;

layout(location = 0) out vec4 fragColor;

float aastep(float x) {
    vec2 grad = vec2(dFdx(x), dFdy(x));
    float afwidth = 0.7 * length(grad);
    return smoothstep(-afwidth, afwidth, x);
}

vec2 calculateCoverUV(vec2 position, vec2 halfSize) {
    float rectAspect = halfSize.x / halfSize.y;
    const float epsilon = 0.001;
    const float imageAspect = 1.0;
    rectAspect = max(rectAspect, epsilon);
    float portrait = step(rectAspect, imageAspect);
    vec2 scale = mix(vec2(1.0, rectAspect / imageAspect), vec2(imageAspect / rectAspect, 1.0), portrait);
    vec2 normalizedPos = (position / halfSize) * 0.5 + 0.5;
    vec2 uv = (normalizedPos - 0.5) / scale + 0.5;
    return clamp(uv, 0.0, 1.0);
}

void main() {
    vec2 halfSize = u_Style.xy;
    float fadeProgress = u_Dynamic1[2];

    float dis = roundedRectSDF(f_Position, halfSize);
    float mask = 1.0 - aastep(dis);

    vec2 currentUV = calculateCoverUV(f_Position, halfSize);
    vec4 currentImage = texture(Sampler0, currentUV);

    vec2 nextUV = calculateCoverUV(f_Position, halfSize);
    vec4 nextImage = texture(Sampler1, nextUV);
    float t = smoothstep(0.0, 1.0, fadeProgress);
    vec4 finalImage = mix(currentImage, nextImage, t);

    fragColor = vec4(finalImage.rgb, finalImage.a * mask * u_Style.a);
}
