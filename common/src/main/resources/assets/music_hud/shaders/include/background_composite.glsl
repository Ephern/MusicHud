#moj_import <music_hud:background_adjust.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

const vec3 LUMA_W = vec3(0.2126, 0.7152, 0.0722);

// HSV saturation: 0 for gray/black, 1 for a fully saturated color.
float colorVividness(vec3 rgb) {
    float maxC = max(rgb.r, max(rgb.g, rgb.b));
    float minC = min(rgb.r, min(rgb.g, rgb.b));
    return maxC > 1e-4 ? (maxC - minC) / maxC : 0.0;
}

vec3 applyHighlightDarkening(vec3 rgb, float strength,
                             float highlightKnee, float highlightFull) {
    vec3 c = clamp(rgb, 0.0, 1.0);
    float value = max(c.r, max(c.g, c.b));

    float knee = clamp(highlightKnee, 0.0, 1.0);
    float full = max(highlightFull, knee + 1e-4);
    float highlight = smoothstep(knee, full, value);

    return rgb * (1.0 - clamp(strength, 0.0, 1.0) * highlight);
}

vec3 applyNaturalSaturation(vec3 rgb, float saturation) {
    float amount = saturation - 1.0;
    float maxC = max(rgb.r, max(rgb.g, rgb.b));
    float minC = min(rgb.r, min(rgb.g, rgb.b));
    float chroma = maxC - minC;
    float relative = maxC > 1e-4 ? chroma / maxC : 0.0;
    float weight = amount > 0.0 ? 1.0 - smoothstep(0.25, 0.9, relative) : 1.0;
    float luma = dot(rgb, LUMA_W);
    return vec3(luma) + (rgb - vec3(luma)) * (1.0 + amount * weight);
}

vec3 applyBrightness(vec3 rgb, float brightness) {
    float b = max(brightness, 0.0);
    if (b <= 1e-4) {
        return vec3(0.0);
    }
    float value = max(rgb.r, max(rgb.g, rgb.b));
    if (value <= 1e-4) {
        return vec3(0.0);
    }
    float mapped = pow(clamp(value, 0.0, 1.0), 1.0 / b);
    return rgb * (mapped / value);
}

vec4 compositeBackground(vec2 screenUV, vec2 coverUV) {
    vec4 scene = vec4(0.0);
    if (u_Adjust2.w > 0.5) {
        scene = texture(Sampler0, screenUV);
        scene.rgb *= 1.0 - clamp(u_Adjust2.z, 0.0, 1.0);
    }
    if (u_Adjust2.y < 0.5) return scene;

    vec3 cover = texture(Sampler1, coverUV).rgb;
    cover = applyNaturalSaturation(cover, u_Adjust.x);
    cover = applyHighlightDarkening(cover, u_Adjust.y, u_Adjust.z, u_Adjust.w);
    cover = clamp(applyBrightness(cover, u_Adjust2.x), 0.0, 1.0);
    if (u_Adjust2.w < 0.5) return vec4(cover, 1.0);

    float opacity = u_Mix.x;
    if (u_Mix.y > 1e-4) opacity *= mix(1.0, colorVividness(cover), u_Mix.y);
    return vec4(mix(scene.rgb, cover, opacity), 1.0);
}
