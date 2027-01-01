#version 150

in vec3 Position;
uniform mat4 PortalViewProjection;
uniform vec4 ParentExit;
out float exitDistance;
out vec4 screen;

void main() {
    exitDistance = dot(ParentExit, vec4(Position, 1.0));
    screen = PortalViewProjection * vec4(Position, 1.0);
    // Keep the portion between the eye and the main near plane. Clip
    // against the screen and the eye, then restore exact depth per pixel.
    gl_Position = vec4(screen.xy, 0.0, screen.w);
}
