#version 330

// PFG - AMD FidelityFX Super Resolution 1.0.2 - RCAS pass
// (Robust Contrast Adaptive Sharpening).
//
// GLSL port of the AMD reference implementation (FsrRcas), following the
// vanilla post-shader conventions: fullscreen triangle from
// core/screenquad.vsh provides texCoord, the input arrives on InSampler and
// the configuration travels in a std140 UBO.

uniform sampler2D InSampler;

layout(std140) uniform FsrConfig {
    float Sharpness; // stops: 0 = maximum sharpness, larger values reduce it
    float Padding0;
    float Padding1;
    float Padding2;
};

in vec2 texCoord;
out vec4 fragColor;

const float kFsrRcasLimit = (0.25 - (1.0 / 16.0)); // This is set at the limit of providing unnatural results for sharpening.

float APrxMedRcpF1(float a) {
    float b = uintBitsToFloat(uint(0x7ef19fff) - floatBitsToUint(a));
    return b * (-b * a + 2.0);
}
vec3 APrxMedRcpF1(vec3 a) {
    vec3 b = uintBitsToFloat(uint(0x7ef19fff) - floatBitsToUint(a));
    return b * (-b * a + 2.0);
}
float AMax3F1(float x, float y, float z) {
    return max(x, max(y, z));
}
vec3 AMax3F1(vec3 x, vec3 y, vec3 z) {
    return max(x, max(y, z));
}
float AMin3F1(float x, float y, float z) {
    return min(x, min(y, z));
}
vec3 AMin3F1(vec3 x, vec3 y, vec3 z) {
    return min(x, min(y, z));
}

void main() {
    // Algorithm uses minimal 3x3 pixel neighborhood.
    //   b
    // d e f
    //   h
    vec2 inputSize = vec2(textureSize(InSampler, 0));
    vec2 pos = texCoord;
    vec2 rcp = vec2(1.0) / inputSize;

    vec3 b = texture(InSampler, pos + rcp * vec2( 0.0, -1.0)).rgb;
    vec3 d = texture(InSampler, pos + rcp * vec2(-1.0,  0.0)).rgb;
    vec3 e = texture(InSampler, pos).rgb;
    vec3 f = texture(InSampler, pos + rcp * vec2( 1.0,  0.0)).rgb;
    vec3 h = texture(InSampler, pos + rcp * vec2( 0.0,  1.0)).rgb;

    // Min and max of ring.
    vec3 mn1 = min(AMin3F1(b, d, f), h);
    vec3 mx1 = max(AMax3F1(b, d, f), h);
    // Immediate constants for peak range.
    vec2 peakC = vec2(1.0, -1.0 * 4.0);
    // Limiters, these need to be high precision RCPs.
    vec3 hitMin = min(mn1, e) / (4.0 * mx1);
    vec3 hitMax = (peakC.x - max(mx1, e)) / (4.0 * mn1 + peakC.y);
    vec3 lobeL = max(-hitMin, hitMax);
    vec3 lobe = max(vec3(-kFsrRcasLimit), min(lobeL, vec3(0.0))) * exp2(-clamp(Sharpness, 0.0, 2.0));

    // Noise removal (lessens the sharpening on noisy areas).
    vec3 nz = 0.25 * b + 0.25 * d + 0.25 * f + 0.25 * h - e;
    nz = clamp(abs(nz) * APrxMedRcpF1(AMax3F1(AMax3F1(b, d, e), f, h) - AMin3F1(AMin3F1(b, d, e), f, h)), 0.0, 1.0);
    nz = -0.5 * nz + 1.0;
    lobe *= nz;

    // Resolve, which needs the medium precision rcp approximation to avoid visible tonality changes.
    vec3 rcpL = APrxMedRcpF1(4.0 * lobe + 1.0);
    vec3 pix = (lobe * b + lobe * d + lobe * h + lobe * f + e) * rcpL;

    fragColor = vec4(clamp(pix, 0.0, 1.0), 1.0);
}
