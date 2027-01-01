#include "create_waterparked:water_flecks.glsl"

out vec4 slideLiquidSprite;
out vec4 slideLiquidFlow;
out vec4 slideLiquidFoam;
out vec4 slideLiquidSurface;
out vec4 slideLiquidCell;
out vec4 slideLiquidDetail;

float wpLiquidSpeed(float q, float last) {
    return q < .5 ? 0.0 : .1 * exp2(11.0 * (q - 1.0) / (last - 1.0));
}
float wpLiquidWave(float z, float side, float bank) {
    const float tau = 6.28318530718;
    float h = sin(tau * (.125 * z + .25 * side));
    return .62 * sin(tau * (.25 * z + .10 * side)) + .25 * sin(tau * (.375 * z - .17 * side + .07 * bank))
         + .13 * sin(tau * (.5 * z + .23 * side + .05 * h));
}

void flw_instanceVertex(in FlwInstance i) {
    vec4 bytes = floor(flw_vertexColor * 255.0 + .5);
    ivec2 data = flw_vertexOverlay;
    vec2 uv = flw_vertexTexCoord;
    // Both backends pass model light in units of 1/256 before instance lighting.
    vec2 cell = floor(flw_vertexLight * 256.0 + .5);
    int code = data.y & 31;
    int face = code / 8;
    float water = float((data.y >> 14) & 1);
    float xi = bytes.a / 255.0;
    float side = 2.0 * xi - 1.0;
    float t = (float(flw_ticks % 1600u) + flw_partialTick) * .05 * i.clockRate;
    float T = uv.y;
    float speed = 0.0, bank = 0.0, depth = 0.0;
    slideLiquidSprite = i.sprite;
    slideLiquidFoam = vec4(i.foam, i.directAtlas);
    slideLiquidCell = vec4(0.0);
    slideLiquidDetail = vec4(0.0, 1.0, 0.0, water);
    flw_vertexColor = i.color;
    flw_vertexOverlay = i.overlay;
    flw_vertexLight = vec2(i.light) / 256.0;
    if (i.directAtlas > .5) {
        int ticks24 = data.x | (((data.y >> 5) & 511) << 15);
        T = float(ticks24) * (80.0 / 16777216.0);
        speed = wpLiquidSpeed(bytes.r, 255.0);
        depth = bytes.b / 255.0;
    } else {
        speed = wpLiquidSpeed(float(data.x), 32767.0);
        depth = bytes.r / 255.0;
        bank = (float((data.y >> 5) & 31) - 15.0) / 15.0;
        float lip = float((data.y >> 10) & 7) / 7.0;
        float x = float((data.y >> 13) & 1);
        float other = wpLiquidSpeed(cell.x, 32767.0);
        float dt = cell.y < .5 ? 0.0 : exp2(-24.0 + 30.0 * (cell.y - 1.0) / 32766.0);
        slideLiquidCell = vec4(mix(speed, other, x), mix(other, speed, x), dt, x);
        float slope = (floor(bytes.b / 8.0) - 15.0) / 15.0;
        float mu = exp2(mod(bytes.b, 8.0) - 2.0);
        slideLiquidDetail = vec4(slope, mu, lip, water);
        // common.frag samples before the material hook. Never expose private flow UVs to it.
        flw_vertexTexCoord = .5 * (i.sprite.xz + i.sprite.yw);
    }
    float activeFlow = smoothstep(.1, .35, speed) * step(.5, i.clockRate);
    bool atlasWater = i.directAtlas > .5 && water > .5;
    bool atlasFoam = atlasWater && face != 2 && activeFlow > 0.0;
    float fast = atlasFoam ? smoothstep(12.0, 30.0, speed) : 0.0;
    // A pinned edge can still carry whitewater at high speed. Elsewhere,
    // zero amplitude also zeros the crest highlight, including the underside.
    float crest = 0.0;
    if (activeFlow > 0.0 && (bytes.g > 0.0 || fast > 0.0)) {
        float l = log2(clamp(speed, .1, 204.8) * 10.0);
        float j = floor(l + .5);
        float f = .1 * exp2(j);
        float w = smoothstep(-.25, .25, l - j);
        // Preserve mix's first operand even at w == 1. Drivers can lower it
        // to low + w * (high - low), with rounding in the subtraction.
        float low = wpLiquidWave(max(.1, .5 * f) * (T - t), side, bank);
        float high = 0.0;
        if (w > 0.0) high = wpLiquidWave(f * (T - t), side, bank);
        crest = activeFlow * mix(low, high, w);
    }
    flw_vertexPos.xyz += i.translation + flw_vertexNormal * (i.amplitude * bytes.g / 255.0 * crest);
    slideLiquidSurface = vec4(depth, xi, bank, float(code));
    float highlight = face == 3 ? .05 * slideLiquidCell.w : max(crest, 0.0) * bytes.g / 255.0;
    slideLiquidFlow = vec4(uv.x, T, t, highlight);
    if (atlasWater) {
        // Keep the baked tile coordinates and Colorwheel's auxiliary mid-UVs.
        // The pack uses these derivatives for its tangent basis. Water motion
        // is carried by the waves, travelling foam and the pack itself.
        bool adapter = i.directAtlas > 1.5;
        float D = depth * (1.0 - .48 * abs(side));
        vec3 tint = mix(vec3(1.07, 1.055, 1.025), vec3(.83, .94, 1.015), D);
        float white = 0.0;
        if (atlasFoam) {
            float edge = smoothstep(.74, .99, abs(side));
            white = activeFlow * (edge * (.075 + .07 * fast) + .055 * fast * max(crest, 0.0));
            if (face == 0) {
                // Direct-atlas shader packs may replace the fragment hook. Leave their UVs intact.
                white += activeFlow * (adapter ? .055 : .12) * wpWaterFlecks(2.0*xi, T-t, .28);
            } else white *= .15;
        }
        flw_vertexColor.rgb = mix(i.color.rgb * mix(vec3(1.0), tint, adapter ? .28 : .68), i.foam, min(adapter ? .08 : .15, white));
    }
}
