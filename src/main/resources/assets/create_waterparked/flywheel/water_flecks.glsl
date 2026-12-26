// Periodic Perlin noise, matching WaterFlecks.kt. Hash integer lattice points only.
float wpFleckDot(ivec2 cell, vec2 d) {
    uint h = uint(cell.x) * 0x1f1f1f1fu ^ uint(cell.y) * 0x45d9f3bu;
    h = (h ^ (h >> 16u)) * 0x7feb352du;
    h ^= h >> 15u;
    float a = (h & 1u) == 0u ? d.x : -d.x;
    float b = (h & 2u) == 0u ? d.y : -d.y;
    return (h & 4u) != 0u ? (a+b)*.70710678 : ((h & 8u) == 0u ? a : b);
}

float wpFleckPerlin(vec2 p) {
    vec2 d = fract(p);
    vec2 f = d*d*d*(d*(6.0*d-15.0)+10.0);
    ivec2 c = ivec2(floor(p.x), mod(floor(p.y), 640.0));
    ivec2 t = ivec2(c.x, c.y == 639 ? 0 : c.y+1);
    return mix(mix(wpFleckDot(c, d), wpFleckDot(c+ivec2(1,0), d-vec2(1,0)), f.x),
               mix(wpFleckDot(t, d-vec2(0,1)), wpFleckDot(t+ivec2(1,0), d-vec2(1)), f.x), f.y);
}

// Use travel time, not texture V: a 1/8 s patch stretches along the local flow as it accelerates.
float wpWaterFlecks(float across, float elapsed, float footprint) {
    vec2 p = vec2(7.0*across+.37, 8.0*elapsed+.19);
    float n = wpFleckPerlin(p);
    float fine = 1.0 - smoothstep(.09,.32,footprint);
    if (fine > 0.0) n += .39*fine*wpFleckPerlin(2.0*p+vec2(17.3,3.7));
    float aa = min(.12, .31*footprint);
    float flecks = .40*smoothstep(.205-aa,.345+aa,n) + .60*smoothstep(.34-aa,.47+aa,n);
    return flecks*(1.0-smoothstep(.24,.60,footprint));
}
