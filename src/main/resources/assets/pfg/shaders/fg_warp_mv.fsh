#version 330

// PFG - reprojection pass of motion-vector frame generation.
//
// The baked vectors (fg_mvec.fsh) are BACKWARD and anchored at the output
// pixels of the final synthetic frame, so this pass is reprojection, not a
// forward warp: output pixel q at timeline position t samples its source in
// the captured frame at
//
//     uvSource(q, t) = q + mv(q) * t
//
// exact at t = 1, linearly interpolated in between.
//
// The FIRST-PERSON HAND must not move with the world: it is view-locked, but it
// is not part of the captured world depth (vanilla clears the depth buffer
// before drawing the hand), so its baked vectors belong to the occluded world
// geometry behind it and would smear the hand across the screen. The post-hand
// depth copy (HandDepthSampler) marks the hand's pixels (depth < 1); output
// hand pixels are taken unwarped from the finished frame, and sources that land
// on the hand fall back to the finished frame as well (there is no hand-free
// world color to sample).
//
// View-locked content (HUD, hand, translucent hotbar frames) is preserved via
// the per-pixel view-locked weight k = dHud/dWorld, computed between the two
// finished captures and the two raw world captures - see main() below.

uniform sampler2D InSampler;        // scene capture (world + hand, warped input)
uniform sampler2D HudSampler;       // finished frame (world + hand + HUD)
uniform sampler2D PrevHudSampler;   // finished frame of the OTHER world frame
uniform sampler2D WorldDstSampler;  // world capture of the OTHER frame (no overlay)
uniform sampler2D MvSampler;        // 16-bit backward motion vectors (nearest)
uniform sampler2D HandDepthSampler; // source-frame post-hand depth mask
uniform sampler2D CurrentHandDepthSampler; // destination-frame post-hand depth mask

// NOTE: named FgParams, NOT FgConfig like fg_mvec.fsh - same-named uniform
// blocks across pipelines collided at the device level (the warp passes
// silently read the BAKE's UBO, so every synthetic walked the full gap).
layout(std140) uniform FgParams
{
    vec4 Params; // x = t (0..1), yzw unused
};

in vec2 texCoord;

out vec4 fragColor;

const float MV_RANGE = 1.0;
const float HAND_DEPTH_EPS = 1.0 / 8192.0;
/**
 * Maximum plausible per-frame screen motion in UV units. At 144 real fps and
 * 720p a fast pan is ~0.02; this cap is deliberately generous. Anything larger
 * is a broken/never-written vector - sampling along it would smear the image
 * (the oval artifact); holding the finished frame's pixel is always the better
 * fallback and is invisible at high real frame rates.
 */
const float MV_MAX_PLAUSIBLE = 0.25;

vec2 decode(vec4 enc) {
    vec2 norm = enc.xy + enc.zw / 255.0;       // [0,1]
    // A never-written (zeroed) buffer must mean "no motion", not the full-range
    // vector -1: guard the degenerate case so a cleared/failed MV bake can
    // never smear the frame diagonally.
    vec2 mv = (norm * 2.0 - 1.0) * MV_RANGE;   // UV units
    return mix(mv, vec2(0.0), step(norm, vec2(1.0 / 255.0)));
}

void main() {
    vec4 hud = texture(HudSampler, texCoord);           // finished frame of the SOURCE frame
    vec4 hudNext = texture(PrevHudSampler, texCoord);   // finished frame of the OTHER frame
    vec4 worldDst = texture(WorldDstSampler, texCoord); // world of the OTHER frame (no overlay)

    float t = Params.x;
    vec2 mv = decode(texture(MvSampler, texCoord));

    // Implausible motion = broken vector (bake failure, encoder mismatch,
    // NaN from a degenerate unprojection): never walk along it - keep the
    // finished frame's pixel instead. The comparison is NaN-safe: NaN fails
    // every comparison, and step() with NaN input yields 0, so the explicit
    // !(x <= limit) form is required to catch NaN vectors.
    float mvLength = length(mv);
    float bad = step(MV_MAX_PLAUSIBLE, mvLength);
    if (!(mvLength <= MV_MAX_PLAUSIBLE)) {
        fragColor = hud;
        return;
    }

    // Backward reprojection: walk this output pixel along its own vector;
    // clamp rejects sources outside the captured image (disocclusions).
    vec2 uvUnclamped = texCoord + mv * t;
    if (!(uvUnclamped.x == uvUnclamped.x) || !(uvUnclamped.y == uvUnclamped.y)
            || abs(uvUnclamped.x) > 1e20 || abs(uvUnclamped.y) > 1e20) {
        fragColor = hud;
        return;
    }
    vec2 uvSrc = clamp(uvUnclamped, vec2(0.0), vec2(1.0));
    vec4 world = texture(InSampler, uvSrc);

    // ------------------------------------------------------------------
    // Per-pixel view-locked weight k (0 = keep finished frame, 1 = warp).
    //
    // A view-locked overlay with world-contribution alpha (1-a) blended over
    // the world changes across the frame gap by dHud = (1-a) * dWorld (the
    // overlay itself is static; the world behind it moves by dWorld, measured
    // between the two RAW world captures). So k = dHud / dWorld reproduces
    // exactly the world fraction of the pixel:
    //   opaque HUD (a=1):  dHud = 0        -> k = 0  (stays finished frame)
    //   pure world (a=0):  dHud = dWorld   -> k = 1  (warps with the world)
    //   translucent a:     dHud = (1-a)dW  -> k = 1-a (hotbar frame shows the
    //                       warped world THROUGH the frame - no glitch)
    // The old all-or-nothing guard ("differ = world, match = overlay") broke
    // every translucent overlay: semi-transparent pixels always differ, so
    // they were warped wholesale and the overlay flickered on synthetics.
    vec3 dWorld = abs(worldDst.rgb - texture(InSampler, texCoord).rgb);
    vec3 dHud = abs(hudNext.rgb - hud.rgb);
    // DEAD zone: below 2/255 the deltas are dithering noise; the floor keeps
    // the division finite and classifies "nothing moved" as finished frame.
    const float DEAD = 2.0 / 255.0;
    vec3 ratio = clamp(dHud / max(dWorld, vec3(DEAD)), vec3(0.0), vec3(1.0));
    float k = max(ratio.r, max(ratio.g, ratio.b));
    if (!(k == k)) {
        k = 0.0; // NaN-safe: NaN fails every comparison
    }
    // Scene cut / teleport: the finished captures differ far more than any
    // continuous camera motion can explain - hold the finished frame (one
    // frame of the old content is invisible at high real frame rates, while
    // warping across a cut smears two unrelated images together).
    float cut = step(0.4, max(dHud.r, max(dHud.g, dHud.b)));
    k = min(k, 1.0 - cut);
    // Broken vectors never warp.
    k = min(k, 1.0 - bad);

    // Hand pixels: view-locked, so the finished frame's hand is exact for
    // camera motion. Covers the output hand pixels AND sources that landed on
    // the hand region of the capture.
    float hand = max(
            max(step(texture(HandDepthSampler, texCoord).r, 1.0 - HAND_DEPTH_EPS),
                    step(texture(HandDepthSampler, uvSrc).r, 1.0 - HAND_DEPTH_EPS)),
            max(step(texture(CurrentHandDepthSampler, texCoord).r, 1.0 - HAND_DEPTH_EPS),
                    step(texture(CurrentHandDepthSampler, uvSrc).r, 1.0 - HAND_DEPTH_EPS)));
    k = min(k, 1.0 - hand);

    fragColor = vec4(mix(hud.rgb, world.rgb, k), hud.a);
}
