#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 PortalViewProjection;
uniform vec4 PortalPlane;
uniform vec4 PortalCrop;
uniform vec3 PortalEye;
out vec4 screen;
out vec3 radial;
out float front;
flat out float sharedRun;
out float opacity;

void main() {
    vec4 p = vec4(Position, 1.0);
    screen = PortalViewProjection * p;
    gl_Position = vec4(screen.xy * PortalCrop.xy + PortalCrop.zw * screen.w, screen.zw);
    front = dot(PortalPlane, p);
    // Eye ray at the aperture, relative to its centre. Keep the common
    // positive denominator to avoid dividing at a parallel viewing angle.
    radial = Position * PortalPlane.w + PortalEye * (PortalPlane.w - front);
    sharedRun = Color.r;
    opacity = Color.a;
}
