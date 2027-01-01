#include "flywheel:util/quaternion.glsl"

// One turn is 2^22 units. Whole ticks wrap exactly, even after hours at high speed.
// Rotate the tread about its local X axis before orienting the deck in the world.
void flw_instanceVertex(in FlwInstance i) {
    uint phase = (flw_ticks * uint(int(i.speed))) & 4194303u;
    float angle = radians(i.offset + (float(phase) + flw_partialTick * i.speed) * (360.0 / 4194304.0));
    float s = sin(angle), c = cos(angle);
    mat2 roll = mat2(c, s, -s, c);
    vec3 p = flw_vertexPos.xyz - .5;
    p.yz = roll * p.yz;
    flw_vertexPos.xyz = i.pos + .5 + rotateByQuaternion(p, i.rotation);
    flw_vertexNormal.yz = roll * flw_vertexNormal.yz;
    flw_vertexNormal = rotateByQuaternion(flw_vertexNormal, i.rotation);
    flw_vertexColor *= i.color;
    flw_vertexOverlay = i.overlay;
    flw_vertexLight = max(flw_vertexLight, vec2(i.light) / 256.0);
}
