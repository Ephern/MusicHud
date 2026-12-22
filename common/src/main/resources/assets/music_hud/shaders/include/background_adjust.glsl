// u_Adjust: saturation, highlight darkening, knee, full
// u_Adjust2: brightness, has fluid, scene darkening, has scene
// u_Mix: fluid opacity, vividness mix, warp gate, mirror the pass output vertically
layout(std140) uniform MHBackgroundAdjust {
    vec4 u_Adjust;
    vec4 u_Adjust2;
    vec4 u_Mix;
};
