void flw_transformBoundingSphere(in FlwInstance i, inout vec3 center, inout float radius) {
    center += i.translation;
    radius += abs(i.amplitude) + 0.01;
}
