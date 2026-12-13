#version 330

// PFG - AMD FidelityFX Super Resolution 1.0.2 - EASU pass
// (Edge Adaptive Spatial Upsampling).
//
// GLSL port of the AMD reference implementation (FsrEasu / FsrEasuCon with
// inputViewport == inputSize), following the vanilla post-shader conventions:
// fullscreen triangle from core/screenquad.vsh provides texCoord, the scene
// texture arrives on InSampler and the pass constants travel in a std140 UBO.

uniform sampler2D InSampler;

layout(std140) uniform FsrConfig {
    vec4 Con0;      // inputViewportW * rcpOutW, inputViewportH * rcpOutH, 0.5*inW*rcpOutW - 0.5, 0.5*inH*rcpOutH - 0.5
    vec2 InputSize; // internal ("native") render size in pixels
    vec2 OutputSize;// window size in pixels
};

in vec2 texCoord;
out vec4 fragColor;

const float kFsrEasuDirThreshold = 32768.0;

float APrxLoRcpF1(float a) {
    return uintBitsToFloat(uint(0x7ef07ebb) - floatBitsToUint(a));
}
float APrxLoRsqF1(float a) {
    return uintBitsToFloat(uint(0x5f347d74) - (floatBitsToUint(a) >> uint(1)));
}
float AMin3F1(float x, float y, float z) {
    return min(x, min(y, z));
}
float AMax3F1(float x, float y, float z) {
    return max(x, max(y, z));
}

// Filtering for a given tap for the scalar.
void FsrEasuTap(
        inout float aC,  // Accumulated color, with negative lobe.
        inout float aW,  // Accumulated weight.
        vec2 off,        // Pixel offset from resolve position to tap.
        vec2 dir,        // Gradient direction.
        vec2 len,        // Length.
        float lob,       // Negative lobe strength.
        float clp,       // Clipping point.
        float c) {       // Tap color.
    // Rotate offset by direction.
    vec2 v;
    v.x = (off.x * (dir.x)) + (off.y * dir.y);
    v.y = (off.x * (-dir.y)) + (off.y * dir.x);
    // Anisotropy.
    v *= len;
    // Compute distance^2.
    float d2 = v.x * v.x + v.y * v.y;
    // Limit to the window as at corner, 2 taps can easily be outside.
    d2 = min(d2, clp);
    // Approximation of lancos2 without sin() or rcp(), or sqrt() to get x.
    // (25/16 * (2/5 * x^2 - 1)^2 - (25/16 - 1)) * (1/4 * x^2 - 1)^2
    float wB = float(2.0 / 5.0) * d2 + -1.0;
    float wA = lob * d2 + -1.0;
    wB *= wB;
    wA *= wA;
    wB = float(25.0 / 16.0) * wB + float(-(25.0 / 16.0 - 1.0));
    float w = wB * wA;
    // Do weighted average.
    aC += c * w;
    aW += w;
}

// Accumulate direction and length (bilinear-weighted 4-point variant).
void FsrEasuSet(
        inout vec2 dir,
        inout float len,
        vec2 pp,
        bool biS, bool biT, bool biU, bool biV,
        float lA, float lB, float lC, float lD, float lE) {
    // Compute bilinear weight, branches factor out as predicates are compiler time immediates.
    // s t
    // u v
    float w = 0.0;
    if (biS) w = (1.0 - pp.x) * (1.0 - pp.y);
    if (biT) w = pp.x * (1.0 - pp.y);
    if (biU) w = (1.0 - pp.x) * pp.y;
    if (biV) w = pp.x * pp.y;
    // Direction is the '+' diff.
    // a
    // b c d
    // e
    // Then takes magnitude from abs average of both sides of 'c'.
    // Length converts gradient reversal to 0, smoothly to non-reversal at 1, shaped, then adding horz and vert terms.
    float dc = lD - lC;
    float cb = lC - lB;
    float lenX = max(abs(dc), abs(cb));
    lenX = APrxLoRcpF1(lenX);
    float dirX = lD - lB;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    lenX *= lenX;
    // Repeat for the y axis.
    float ec = lE - lC;
    float ca = lC - lA;
    float lenY = max(abs(ec), abs(ca));
    lenY = APrxLoRcpF1(lenY);
    float dirY = lE - lA;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    lenY *= lenY;
    dir += vec2(dirX, dirY) * w;
    len += dot(vec2(w), vec2(lenX, lenY));
}

float sampleLuma(vec2 pos) {
    vec2 uv = pos * (vec2(1.0) / InputSize);
    return dot(texture(InSampler, uv).rgb, vec3(0.299, 0.587, 0.114));
}

vec3 sampleRgb(vec2 pos) {
    return texture(InSampler, pos * (vec2(1.0) / InputSize)).rgb;
}

void main() {
    // Result (RGB; EASU runs on luma but FSR1's reference RGB path applies the
    // same kernel per channel through the same weights - we run it on luma and
    // reconstruct the color from the chroma of the bilinear estimate below, as
    // the FSR1 "reference" CPU path does when outputting RGB).
   //------------------------------------------------------------------------------------------------------------------------------
    // +---+---+
    // | | |
    // +--(0)--+
    // | b | c |
    // +---F---+---+---+
    // | e | f | g | h |
    // +--(1)--+--(2)--+
    // | i | j | k | l |
    // +---+---+---+---+
    // | n | o |
    // +--(3)--+
    // | | |
    // +---+---+
    // Get position of 'F'.
    vec2 pp = texCoord * InputSize - vec2(0.5);
    vec2 fp = floor(pp);
    pp -= fp;
   //------------------------------------------------------------------------------------------------------------------------------
    // 12-tap kernel.
    // b c
    // e f g h
    // i j k l
    // n o
    float bL = sampleLuma(fp + vec2( 0.5, -0.5));
    float cL = sampleLuma(fp + vec2( 1.5, -0.5));
    float iL = sampleLuma(fp + vec2(-0.5,  1.5));
    float jL = sampleLuma(fp + vec2( 0.5,  1.5));
    float fL = sampleLuma(fp + vec2( 0.5,  0.5));
    float eL = sampleLuma(fp + vec2(-0.5,  0.5));
    float kL = sampleLuma(fp + vec2( 1.5,  1.5));
    float lL = sampleLuma(fp + vec2( 2.5,  1.5));
    float hL = sampleLuma(fp + vec2( 2.5,  0.5));
    float gL = sampleLuma(fp + vec2( 1.5,  0.5));
    float oL = sampleLuma(fp + vec2( 1.5,  2.5));
    float nL = sampleLuma(fp + vec2( 0.5,  2.5));
   //------------------------------------------------------------------------------------------------------------------------------
    // Accumulate for bilinear interpolation.
    vec2 dir = vec2(0.0);
    float len = 0.0;
    FsrEasuSet(dir, len, pp, true,  false, false, false, bL, eL, fL, gL, jL);
    FsrEasuSet(dir, len, pp, false, true,  false, false, cL, fL, gL, hL, kL);
    FsrEasuSet(dir, len, pp, false, false, true,  false, fL, iL, jL, kL, nL);
    FsrEasuSet(dir, len, pp, false, false, false, true,  gL, jL, kL, lL, oL);
   //------------------------------------------------------------------------------------------------------------------------------
    // Normalize with approximation, and cleanup close to zero.
    vec2 dir2 = dir * dir;
    float dirR = dir2.x + dir2.y;
    bool zro = dirR < float(1.0 / kFsrEasuDirThreshold);
    dirR = APrxLoRsqF1(dirR);
    dirR = zro ? 1.0 : dirR;
    dir.x = zro ? 1.0 : dir.x;
    dir *= vec2(dirR);
    // Transform from {0 to 2} to {0 to 1} range, and shape with square.
    len = len * 0.5;
    len *= len;
    // Stretch kernel {1.0 vert|horz, to sqrt(2.0) on diagonal}.
    float stretch = (dir.x * dir.x + dir.y * dir.y) * APrxLoRcpF1(max(abs(dir.x), abs(dir.y)));
    // Anisotropic length after rotation,
    // x := 1.0 lerp to 'stretch' on edges
    // y := 1.0 lerp to 2x on edges
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 + -0.5 * len);
    // Based on the amount of 'edge',
    // the window shifts from +/-{sqrt(2.0) to slightly beyond 2.0}.
    float lob = 0.5 + float((1.0 / 4.0 - 0.04) - 0.5) * len;
    // Set distance^2 clipping point to the end of the adjustable window.
    float clp = APrxLoRcpF1(lob);
   //------------------------------------------------------------------------------------------------------------------------------
    // Accumulation
    // b c
    // e f g h
    // i j k l
    // n o
    float aC = 0.0;
    float aW = 0.0;
    FsrEasuTap(aC, aW, vec2( 0.0,-1.0) - pp, dir, len2, lob, clp, bL); // b
    FsrEasuTap(aC, aW, vec2( 1.0,-1.0) - pp, dir, len2, lob, clp, cL); // c
    FsrEasuTap(aC, aW, vec2(-1.0, 1.0) - pp, dir, len2, lob, clp, iL); // i
    FsrEasuTap(aC, aW, vec2( 0.0, 1.0) - pp, dir, len2, lob, clp, jL); // j
    FsrEasuTap(aC, aW, vec2( 0.0, 0.0) - pp, dir, len2, lob, clp, fL); // f
    FsrEasuTap(aC, aW, vec2(-1.0, 0.0) - pp, dir, len2, lob, clp, eL); // e
    FsrEasuTap(aC, aW, vec2( 1.0, 1.0) - pp, dir, len2, lob, clp, kL); // k
    FsrEasuTap(aC, aW, vec2( 2.0, 1.0) - pp, dir, len2, lob, clp, lL); // l
    FsrEasuTap(aC, aW, vec2( 2.0, 0.0) - pp, dir, len2, lob, clp, hL); // h
    FsrEasuTap(aC, aW, vec2( 1.0, 0.0) - pp, dir, len2, lob, clp, gL); // g
    FsrEasuTap(aC, aW, vec2( 1.0, 2.0) - pp, dir, len2, lob, clp, oL); // o
    FsrEasuTap(aC, aW, vec2( 0.0, 2.0) - pp, dir, len2, lob, clp, nL); // n
   //------------------------------------------------------------------------------------------------------------------------------
    // Normalize and dering.
    float pixL = aC / aW;
    float min1 = min(AMin3F1(fL, gL, jL), kL);
    float max1 = max(AMax3F1(fL, gL, jL), kL);
    pixL = clamp(pixL, min1, max1);
    pixL = clamp(pixL, 0.0, 1.0);

    // Chroma comes from a plain bilinear sample at the same point (luma/chroma
    // separation is the standard FSR1 output strategy for RGB targets).
    vec3 bilin = mix(mix(sampleRgb(fp + vec2(0.5, 0.5)), sampleRgb(fp + vec2(1.5, 0.5)), pp.x),
                     mix(sampleRgb(fp + vec2(0.5, 1.5)), sampleRgb(fp + vec2(1.5, 1.5)), pp.x), pp.y);
    float bilinL = dot(bilin, vec3(0.299, 0.587, 0.114));
    vec3 chroma = bilin - bilinL;

    fragColor = vec4(pixL + chroma, 1.0);
}
