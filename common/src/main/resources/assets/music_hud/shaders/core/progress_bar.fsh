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

// u_Gradient: (gradientLength, rightOffset, transitionBorderRate)
layout(std140) uniform MHProgressStyle {
    vec3 u_Gradient;
    vec4 u_PlayedColor;
    vec4 u_CurrentColor;
    vec4 u_BackgroundColor;
};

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

float roundedRectSDF(vec2 position, vec2 halfSize) {
    float r = cornerRadius(position);
    vec2 d = abs(position) - halfSize + r;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

void main() {
    vec2 halfSize = vec2(u_Style.x, u_Style.y);
    float progress = clamp(u_Dynamic1[1], 0.0, 1.0);

    float gradientLength = max(u_Gradient.x, 0.0001);
    float gradientRightOffset = u_Gradient.y;

    float bgDis = roundedRectSDF(f_Position, halfSize);
    float bgMask = 1.0 - aastep(bgDis);

    float fillWidth = halfSize.x * progress;
    float fillOffsetX = halfSize.x - fillWidth;
    vec2 fillPos = f_Position + vec2(fillOffsetX, 0.0);

    float fillDis = roundedRectSDF(fillPos, vec2(fillWidth, halfSize.y));
    float fillMask = 1.0 - aastep(fillDis);

    float distFromFillRight = fillWidth - fillPos.x;
    float t = clamp(distFromFillRight / gradientLength, 0.0, 1.0);

    vec4 gradientColor = mix(u_CurrentColor, u_PlayedColor, t);

    float fadingIn = 1.0 - step(u_Gradient.z, progress);
    float full = step(u_Gradient.z, progress) * step(progress, 1.0 - u_Gradient.z);
    float fadingOut = 1.0 - step(progress, 1.0 - u_Gradient.z);
    float indicatorAlpha = fadingIn * progress / u_Gradient.z
                         + full * 1.0
                         + fadingOut * (1.0 - progress) / u_Gradient.z;

    vec4 dstColor = u_BackgroundColor;
    float dstAlpha = dstColor.a * bgMask;

    vec4 srcColor = gradientColor;
    float srcAlpha = srcColor.a * fillMask * indicatorAlpha;

    float outAlpha = srcAlpha + dstAlpha * (1.0 - srcAlpha);
    vec3 finalRGB = (srcColor.rgb * srcAlpha + dstColor.rgb * dstAlpha * (1.0 - srcAlpha)) / max(outAlpha, 0.0001);

    fragColor = vec4(finalRGB, outAlpha * u_Style.a);
}
