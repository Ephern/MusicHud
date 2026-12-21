#version 150

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// u_Style: (halfWidth, halfHeight, cornerRadius, alpha)
layout(std140) uniform MHPosition {
    mat4 u_Translation;
    vec4 u_Style;
    vec4 u_Radii;
};

#moj_import <music_hud:background_warp.glsl>

// Affine rows. ModelViewMat already includes the backend GUI depth.
layout(std140) uniform MHHudTransform {
    vec4 u_PoseX;
    vec4 u_PoseY;
};

in vec3 Position;
in vec2 UV0;

out vec2 f_Position;
out vec2 fluidUV;

void main() {
    fluidUV = Position.xy;
    vec2 p = warpPosition(fluidUV, UV0);
    f_Position = (p * 2.0 - 1.0) * u_Style.xy;
    vec3 local = vec3(f_Position, 1.0);
    vec2 posed = vec2(dot(u_PoseX.xyz, local), dot(u_PoseY.xyz, local));
    vec4 translated = u_Translation * vec4(posed, u_PoseX.w, 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(translated.xy, u_PoseX.w, 1.0);
}
