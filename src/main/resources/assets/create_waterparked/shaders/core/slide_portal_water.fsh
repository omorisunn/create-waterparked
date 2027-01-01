#version 150

uniform sampler2D Sampler0;
uniform vec4 PortalOverlap;
uniform vec2 PortalExtent;
in vec4 screen;
in vec3 radial;
in float front;
flat in float sharedRun;
in float opacity;
out vec4 fragColor;

void main() {
    float weight = opacity;
    if (front < 0.0) {
        // A dry gap, another material or a disjoint bank ends at the cut.
        // Only fade after both wet skins cover the wall behind the cut.
        if (sharedRun < 0.5 || -front >= PortalExtent.y ||
            dot(radial, PortalOverlap.xyz) < length(radial) * PortalOverlap.w) discard;
        weight *= 1.0 - smoothstep(PortalExtent.x, PortalExtent.y, -front);
    }
    vec2 uv = screen.xy / screen.w * 0.5 + 0.5;
    vec2 edge = 0.5 / vec2(textureSize(Sampler0, 0));
    fragColor = vec4(texture(Sampler0, clamp(uv, edge, 1.0 - edge)).rgb, weight);
}
