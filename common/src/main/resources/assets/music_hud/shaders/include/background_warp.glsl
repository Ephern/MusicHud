#moj_import <music_hud:background_adjust.glsl>

// Both the identity quad and resident mesh use Position.xy for the cover UV and UV0 for the target.
vec2 warpPosition(vec2 uv, vec2 target) {
    return mix(uv, target, u_Mix.z);
}
