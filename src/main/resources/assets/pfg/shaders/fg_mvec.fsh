#version 330

// PFG - motion vector pass (frame generation mode 2: "motion vectors").
//
// Bakes BACKWARD reprojection vectors, anchored at the output pixels of the
// final synthetic frame (t = 1): for every output pixel q,
//
//     world  = InvVP_final * clip(q, depth(q))
//     mv(q)  = project_VP_captured(world) - q
//
// The warp pass then REPROJECTS (it does not forward-warp): the output pixel
// walks backwards along its OWN vector
//
//     uvSource(q, t) = q + mv(q) * t
//
// which is exact at t = 1 and linearly interpolated in between. Because the
// vector is anchored at - and sampled at - the output pixel, surfaces no longer
// double-image the way they do with forward (source-anchored) vectors.
//
// depth(q) is the captured world depth resampled at q - the best available
// approximation of the synthetic frame's depth (26.1.2 exposes no floating-point
// renderable formats; motion is reconstructed from DEPTH32 by reprojection).
//
// Encoding: 16-bit fixed point spread over RGBA8 (R,G = high bytes, B,A = low
// bytes). Range: +-1.0 UV units (MV_RANGE) -> 16-bit step ~ 3e-5 UV
// (~0.05 px @ 1080p).
//
// Conventions match the vanilla post-shaders: fullscreen triangle from
// core/screenquad.vsh provides texCoord; configuration travels in one std140 UBO.

uniform sampler2D DepthSampler; // world depth at internal resolution (nearest)

layout(std140) uniform FgConfig
{
    mat4 InvVpNextFinal; // inverse view-projection of the final synthetic camera
    mat4 VpCaptured;     // view-projection of the captured (real) frame
};

in vec2 texCoord;

out vec4 fragColor;

const float MV_RANGE = 1.0;

void main() {
    float depth = texture(DepthSampler, texCoord).r;

    // This output pixel's clip position in the final synthetic frame
    // (OpenGL NDC z: [-1, 1], depth buffer in [0, 1]).
    vec4 clipNext = vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);

    // Same world point seen by the captured camera. Vanilla 26.1.2 uses an
    // INFINITE far plane (clip w = -z_view), so sky pixels (depth = 1.0)
    // unproject to a point with w = 0 exactly: dividing would produce NaN
    // vectors that poison the whole reprojection. The correct limit is a
    // DIRECTION: a point at infinity is unaffected by translation, so it is
    // reprojected with w = 0 into the captured camera (pure rotation - exactly
    // how the sky moves between frames).
    vec4 world = InvVpNextFinal * clipNext;
    vec4 clipCaptured;
    if (abs(world.w) < 1e-4) {
        clipCaptured = VpCaptured * vec4(world.xyz, 0.0);
    } else {
        clipCaptured = VpCaptured * vec4(world.xyz / world.w, 1.0);
    }
    // abs(): a point behind the captured camera (w < 0) flips the projection;
    // the magnitude stays huge, the warp pass' plausibility guard rejects it.
    vec2 uvCaptured = (clipCaptured.xy / max(abs(clipCaptured.w), 1e-5)) * 0.5 + 0.5;

    // Backward vector: from this output pixel to its source in the captured frame.
    vec2 mv = clamp(uvCaptured - texCoord, vec2(-MV_RANGE), vec2(MV_RANGE));

    // 16-bit fixed point split over RGBA8.
    vec2 norm = mv * (0.5 / MV_RANGE) + 0.5;   // [0,1]
    vec2 hi = floor(norm * 255.0) / 255.0;
    vec2 lo = fract(norm * 255.0);
    fragColor = vec4(hi, lo);
}
