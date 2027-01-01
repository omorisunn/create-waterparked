#version 150

uniform sampler2D Sampler0;
uniform vec4 PortalCrop;
in float exitDistance;
in vec4 screen;
out vec4 fragColor;

void main() {
    // The virtual eye may be several blocks behind the preceding exit.
    if (exitDistance <= 0.0) discard;
    gl_FragDepth = clamp((screen.z / screen.w) * 0.5 + 0.5, 0.0, 1.0);
    vec2 uv = gl_FragCoord.xy * PortalCrop.xy + PortalCrop.zw;
    vec2 halfTexel = 0.5 / vec2(textureSize(Sampler0, 0));
    fragColor = vec4(texture(Sampler0, clamp(uv, halfTexel, 1.0 - halfTexel)).rgb, 1.0);
}
