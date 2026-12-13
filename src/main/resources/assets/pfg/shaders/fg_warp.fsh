#version 330

// PFG - depth-reprojection pass of frame generation (mode 1).
//
// For every output pixel of the synthetic frame at timeline position t:
//  1. sample the captured world depth (internal-resolution DEPTH32 copy),
//  2. treat it as the synthetic frame's depth and form its clip position,
//  3. reproject it into the captured image with one combined matrix
//     (Reproject = VP_captured * VP_synthetic^-1, uploaded from Java),
//  4. sample the scene capture at the resulting position (backward
//     reprojection).
//
// The FIRST-PERSON HAND must not move with the world: it is view-locked, but it
// is not part of the captured world depth (vanilla clears the depth buffer
// before drawing the hand), so warping it would smear it with the motion of the
// occluded world geometry behind it. The post-hand depth copy (HandDepthSampler)
// marks the hand's pixels (depth < 1); output hand pixels are taken unwarped
// from the finished frame, and sources that land on the hand fall back to the
// finished frame as well (there is no hand-free world color to sample).
//
// View-locked content (HUD, hand, translucent hotbar frames) is preserved via
// the per-pixel weight k = dHud/dWorld - see fg_warp_mv.fsh.

uniform sampler2D InSampler;        // scene capture (world + hand)
uniform sampler2D HudSampler;       // finished frame (world + hand + HUD)
uniform sampler2D DepthSampler;     // captured world depth (DEPTH32, nearest)
uniform sampler2D PrevHudSampler;   // finished frame of the OTHER world frame
uniform sampler2D WorldDstSampler;  // world capture of the OTHER frame (no overlay)
uniform sampler2D HandDepthSampler; // post-hand depth: only the hand has depth < 1

// NOTE: named FgParams, NOT FgConfig like fg_mvec.fsh - same-named uniform
// blocks across pipelines collided at the device level (see fg_warp_mv.fsh).
layout(std140) uniform FgParams
{
    mat4 Reproject; // VP_captured * VP_synthetic^-1
};

in vec2 texCoord;

out vec4 fragColor;

const float HAND_DEPTH_EPS = 1.0 / 8192.0;

void main() {
    vec4 hud = texture(HudSampler, texCoord);
    vec4 hudNext = texture(PrevHudSampler, texCoord);   // finished frame of the OTHER frame
    vec4 worldDst = texture(WorldDstSampler, texCoord); // world of the OTHER frame (no overlay)

    float depth = texture(DepthSampler, texCoord).r;

    // Clip position the synthetic frame would have produced for this pixel
    // (OpenGL NDC: z in [-1, 1], depth buffer in [0, 1]).
    vec4 clipSyn = vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);

    // Same world point seen by the captured camera. The combined matrix maps
    // the synthetic clip position through world space into the captured camera.
    // Points AT/BEHIND the captured camera plane (w ~ 0 or w < 0 - fast pans,
    // sky directions, disocclusions) have no valid image location: their
    // division would explode or produce NaN (NaN silently defeats the screen
    // plausibility checks below), so such pixels hold the finished frame.
    vec4 clipCap = Reproject * clipSyn;
    float w = clipCap.w;
    vec4 fallback = vec4(0.0);
    // Valid sources are strictly in front of the captured camera (w > 0); the
    // homogeneous w = 0 case that survives here is a sky direction parallel to
    // the captured image plane - it has no finite image location either.
    if (!(w > 1e-3)) {
        fallback = vec4(1.0);
    }
    vec2 ndcCap = clipCap.xy / max(w, 1e-3);
    if (!(ndcCap.x == ndcCap.x) || !(ndcCap.y == ndcCap.y)
            || abs(ndcCap.x) > 1e20 || abs(ndcCap.y) > 1e20) {
        fallback = vec4(1.0);
    }
    if (fallback.r > 0.5) {
        fragColor = hud;
        return;
    }
    vec2 uvSrc = clamp(ndcCap * 0.5 + 0.5, vec2(0.0), vec2(1.0));
    vec4 world = texture(InSampler, uvSrc);

    // ------------------------------------------------------------------
    // Per-pixel view-locked weight k (0 = keep finished frame, 1 = warp).
    // The overlay-blend algebra: a view-locked overlay with world alpha (1-a)
    // changes across the gap by dHud = (1-a) * dWorld, so k = dHud/dWorld
    // reconstructs the warped world THROUGH translucent overlays (the hotbar
    // fix) while opaque HUD (k=0) and pure world (k=1) stay exact. See
    // fg_warp_mv.fsh for the full derivation.
    vec3 dWorld = abs(worldDst.rgb - texture(InSampler, texCoord).rgb);
    vec3 dHud = abs(hudNext.rgb - hud.rgb);
    const float DEAD = 2.0 / 255.0;
    vec3 ratio = clamp(dHud / max(dWorld, vec3(DEAD)), vec3(0.0), vec3(1.0));
    float k = max(ratio.r, max(ratio.g, ratio.b));
    if (!(k == k)) {
        k = 0.0; // NaN-safe
    }
    // Scene cut / teleport: finished captures differ far more than any
    // continuous camera motion can explain - hold the finished frame.
    float cut = step(0.4, max(dHud.r, max(dHud.g, dHud.b)));
    k = min(k, 1.0 - cut);
    // Disocclusions / behind-camera / NaN sources: hold the finished frame.
    k = min(k, 1.0 - max(fallback.r, 0.0));

    // Hand pixels: view-locked, so the finished frame's hand is exact for
    // camera motion. Covers the output hand pixels AND sources that landed on
    // the hand region of the capture.
    float hand = max(
            step(texture(HandDepthSampler, texCoord).r, 1.0 - HAND_DEPTH_EPS),
            step(texture(HandDepthSampler, uvSrc).r, 1.0 - HAND_DEPTH_EPS));
    k = min(k, 1.0 - hand);

    fragColor = vec4(mix(hud.rgb, world.rgb, k), hud.a);
}
