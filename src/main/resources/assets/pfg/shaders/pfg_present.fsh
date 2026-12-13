#version 330

// PFG - synthetic-frame presentation (legacy-GL backend).
// Draws the finished synthetic frame into the default (window) framebuffer.
// Both the texture-backed render target and the OpenGL window framebuffer use
// bottom-left texture/raster coordinates, so the fullscreen pass must preserve
// the UV orientation (no vertical flip).

uniform sampler2D InSampler;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    fragColor = texture(InSampler, texCoord);
}
