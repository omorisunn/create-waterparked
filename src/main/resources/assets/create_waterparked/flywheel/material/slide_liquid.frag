#include "create_waterparked:water_flecks.glsl"

in vec4 slideLiquidSprite;
in vec4 slideLiquidFlow;
in vec4 slideLiquidFoam;
in vec4 slideLiquidSurface;
in vec4 slideLiquidCell;
in vec4 slideLiquidDetail;

// Derivatives are taken in the continuous, unfolded domain, before any divergent sampling.
vec2 wpLiquidFold(vec2 p) {
    vec2 m = 1.0 - abs(mod(p, 2.0) - 1.0);
    vec2 a = min(m, 1.0 - m);
    vec2 q = min(vec2(1.0), a * 25.0);
    vec2 y = a * q * (2.0 - q);
    return mix(y, 1.0 - y, step(vec2(.5), m));
}
vec4 wpLiquidRead(vec2 p, vec2 dx, vec2 dy, vec4 rect) {
    return textureGrad(flw_diffuseTex, rect.xy + rect.zw * wpLiquidFold(p), dx * rect.zw, dy * rect.zw);
}

// xyz = pulsating edge, fine streamers and glint. w = two depths of caustics.
vec4 wpLiquidOptics(vec2 domain, vec2 footprint, float side, float bank, float depth, float rush,
                    float vapor, float nearWeight, float detail, float aa, float motion, float lip,
                    float muGain, int style, bool water, out vec2 warp, out vec2 micro, out float poreShade) {
    const float tau = 6.28318530718;
    float U = domain.x, z = domain.y;
    float outer = max(0.0, side * bank), inner = max(0.0, -side * bank);
    float d = 1.0 - abs(side);
    float wheel = (1.0 - smoothstep(.03, .36, d)) * (.35 + .65 * outer);
    float h0 = sin(tau * (.75 * U + .375 * z + .13));
    float h1 = sin(tau * (-1.25 * U + .625 * z + .37 + .055 * h0));
    float h2 = sin(tau * (2.5 * U + .25 * z + .19 + .06 * h1 + .035 * wheel * h0));
    float h3 = sin(tau * (5.0 * U + .5 * z + .73 + .07 * h2));
    float n = .55 * h2 + .28 * h3 + .17 * h1;
    float g = (1.0 - lip) * motion * nearWeight * muGain;
    float A = (.004 + .018 * rush + .012 * outer) * g;
    warp = A * vec2(.55 * h0 + .32 * h1 + .32 * wheel * h2, .55 * h1 - .24 * wheel * h0);
    micro = vec2(1.37 * U + .29 + .035 * h1, 1.25 * z + .43 + .025 * h2);
    float clump = smoothstep(-.55, .65, .64 * h0 + .36 * h1);
    float width = clamp((.055 + .10 * rush + .105 * outer - .030 * inner) * (.75 + .45 * clump), .035, .30);
    if (style == 2) width *= .72;
    float film = 1.0 - smoothstep(.018, .062 + aa, d);
    float lace = 1.0 - smoothstep(.45 * width, width + aa, d);
    float ring = 0.0, hole = 0.0;
    poreShade = 0.0;
    // 26 cells per 8 z units. Fade to zero inside each cell before its hash changes.
    float size = max(14.0 * aa, 3.25 * footprint.y);
    float pores = (1.0 - smoothstep(.28, .76, size)) * detail * (1.0 - lip);
    if (pores > .001 && d < .40 && style != 1) {
        vec2 p = vec2(14.0 * d + .20 * h1, 3.25 * z + .12 * h0);
        vec2 id = floor(p);
        id.y = mod(id.y, 26.0);
        id.x += side < 0.0 ? 37.0 : 0.0;
        vec3 hash3 = fract(id.xyx * vec3(.1031, .1030, .0973));
        hash3 += dot(hash3, hash3.yzx + 33.33);
        hash3 = fract((hash3.xxy + hash3.yzz) * hash3.zyx);
        vec2 delta = fract(p) - .5 - .18 * (hash3.xy - .5);
        float radius = .125 + .115 * hash3.z;
        float dist = length(delta);
        float gate = pores * (1.0 - smoothstep(.32, .40, d)) * (1.0 - smoothstep(.33, .405, dist));
        float soft = clamp(size, .035, .20);
        ring = gate * (1.0 - smoothstep(.02, .055 + soft, abs(dist - radius)));
        hole = gate * (1.0 - smoothstep(.19 * radius, .8 * radius + .4 * soft, dist));
        poreShade = ring * clamp(dot(delta, vec2(-.65, .75)) / radius, -1.0, 1.0);
    }
    float edge = (.075 + .48 * rush + .20 * outer) * lace * (.38 + .62 * clump);
    edge = edge * (1.0 - .76 * hole) + (.055 + .11 * rush) * film + .36 * ring * lace;
    float line = smoothstep(.42, .82, n + .16 * h0) * smoothstep(.05, .32, d);
    float core = min(.32, .40 * line * vapor * muGain) * detail * (1.0 - lip);
    float sheen = smoothstep(.50, .97, h0 * h1) * (.055 + .07 * rush);
    float focus = 0.0;
    if (water && detail > 0.0) {
        // Two refracted depths move with the water; no extra scrolling clock or screen-space history.
        float under = sin(tau * (1.75 * U - .375 * z + .16 * depth + .045 * h0));
        float deep = sin(tau * (-2.25 * U + .625 * z - .27 * depth + .065 * h1));
        float c0 = 1.0 - smoothstep(.02, .19 + aa, abs(under + .62 * h2));
        float c1 = 1.0 - smoothstep(.025, .17 + aa, abs(deep + .57 * h3));
        focus = min(.12, (.067 * c0 + .048 * c1) * (1.0 - .40 * depth)) * detail;
        sheen += min(.12, .12 * smoothstep(.70, .98, h2 * h3) * (.35 + .65 * rush)) * detail;
    }
    if (style == 1) return vec4(lace * (.38 + .43 * clump), 0.0,
        (1.0 - smoothstep(.025, .095, abs(h0 + .55 * h1))) * smoothstep(.12, .55, d), 0.0);
    return vec4(edge, core, sheen * nearWeight * (1.0 - lip), focus * (1.0 - lip));
}

vec4 wpLiquidKernel(vec2 p, vec2 dx, vec2 dy, vec4 rect, float width, float amount) {
    vec4 base = wpLiquidRead(p, dx, dy, rect);
    if (amount > .001 && width > .0001) {
        vec2 shift = vec2(0.0, width);
        vec4 pair = wpLiquidRead(p - shift, dx, dy, rect) + wpLiquidRead(p + shift, dx, dy, rect);
        base = mix(base, .5 * base + .25 * pair, amount);
    }
    return base;
}

void flw_materialFragment() {
    int code = int(floor(slideLiquidSurface.w + .5));
    int face = code / 8;
    // Face and atlas mode are constant across the entire primitive. Reject
    // the hidden skin and finish pack shading before evaluating local flow.
    if (face == 2 && !gl_FrontFacing) discard;
    float transmission = gl_FrontFacing ? 1.0 : (face == 0 ? .68 : .80);
    if (slideLiquidFoam.w > .5) {
        flw_fragColor.a *= transmission;
        return;
    }
    int style = code % 8;
    float U = slideLiquidFlow.x, T = slideLiquidFlow.y, clock = slideLiquidFlow.z;
    float side = 2.0 * slideLiquidSurface.y - 1.0;
    float bank = slideLiquidSurface.z;
    float d = 1.0 - abs(side);
    float slope = slideLiquidDetail.x, lip = slideLiquidDetail.z;
    float mu = max(.25, slideLiquidDetail.y);
    bool water = slideLiquidDetail.w > .5;
    float x = clamp(slideLiquidCell.w, 0.0, 1.0);
    float v0 = slideLiquidCell.x, v1 = slideLiquidCell.y;
    // A static cell has two zero codes; protect both log arguments even on a mixed/degenerate cell.
    float r = (max(.1, v1) - max(.1, v0)) / max(.1, v0);
    float ratio = x + .5 * r * x * (1.0 - x);
    if (abs(r) >= .001) ratio = log(max(.0001, 1.0 + r * x)) / log(max(.0001, 1.0 + r));
    T += (ratio - x) * slideLiquidCell.z;
    float v = mix(v0, v1, smoothstep(0.0, 1.0, x));
    // Evaluate derivatives before branching on the interpolated speed.
    vec2 dx = dFdx(vec2(U, T)), dy = dFdy(vec2(U, T));
    float aa = clamp(fwidth(side), .004, .055);
    vec2 lo = slideLiquidSprite.xz, span = slideLiquidSprite.yw - lo;
    vec2 pixels = max(abs(span) * vec2(textureSize(flw_diffuseTex, 0)), vec2(1.0));
    vec2 pad = min(vec2(.49), .5 / pixels);
    vec4 rect = vec4(lo + pad * span, (1.0 - 2.0 * pad) * span);
    float cap = face == 3 ? slideLiquidFlow.w : 0.0;
    if (v <= .100001) {
        float staticRate = v <= 0.0 ? 1.0 : .1;
        flw_sampleColor = wpLiquidRead(vec2(U, staticRate * T + cap), dx * vec2(1.0, staticRate), dy * vec2(1.0, staticRate), rect);
        flw_fragColor = flw_sampleColor * flw_vertexColor;
        flw_fragColor.a *= transmission;
        return;
    }
    float motion = smoothstep(.1, .35, v);
    float l = log2(clamp(v, .1, 204.8) * 10.0);
    float j = floor(l + .5);
    float fB = .1 * exp2(j), fA = max(.1, .5 * fB);
    float w = smoothstep(-.25, .25, l - j);
    vec2 extent = abs(dx) + abs(dy);
    float fleckFootprint = max(7.0 * extent.x, 8.0 * extent.y);
    vec2 footprint = extent * vec2(1.0, mix(fA, fB, w));
    float size = max(footprint.x, footprint.y);
    float mid = smoothstep(4.0, 12.0, v), fast = smoothstep(12.0, 30.0, v);
    float outer = max(0.0, side * bank);
    float down = max(0.0, slope);
    float rush = clamp((.42 * mid + .58 * fast) * (.65 + .35 * down) + .22 * outer, 0.0, 1.0);
    float vapor = clamp(.56 * fast + .22 * mid * down + .38 * outer * mid, 0.0, 1.0);
    float muGain = mix(.55, 1.0, clamp(inversesqrt(mu), .35, 1.15));
    float nearWeight = 1.0 - smoothstep(.085, .36, size);
    float detail = face == 0 ? 1.0 - smoothstep(.035, .18, size) : 0.0;
    float depth = clamp(slideLiquidSurface.x * (1.0 - .48 * abs(side)) + .14 * outer, 0.0, 1.0);
    float B = muGain * (.028 * mid + .112 * fast);
    float sideGain = (face == 0 ? 1.0 : (face == 2 ? 0.0 : .15));
    float amount = (.18 * mid + .34 * fast) * detail * (1.0 - lip) * smoothstep(.045, .30, d);
    if (style == 1) amount *= .55;
    // At most one pair of side taps, fading to zero before ownership changes at w=.5.
    float dominant = smoothstep(.0, .42, abs(w - .5));
    float detailFade = smoothstep(.25, .45, abs(l - j)) * detail * (1.0 - lip) * motion;
    vec4 sampleSum = vec4(0.0), effects = vec4(0.0);
    float poreShade = 0.0;
    for (int band = 0; band < 2; ++band) {
        float weight = band == 0 ? 1.0 - w : w;
        if (weight <= 0.0) continue;
        float f = band == 0 ? fA : fB;
        vec2 domain = vec2(U, f * (T - clock) + cap);
        vec2 gx = dx * vec2(1.0, f), gy = dy * vec2(1.0, f);
        vec2 warp = vec2(0.0), micro = vec2(0.0);
        float shade = 0.0;
        if (face != 2) {
            effects += weight * wpLiquidOptics(domain, footprint, side, bank, depth, rush, vapor, nearWeight,
                detail, aa, motion, lip, muGain, style, water, warp, micro, shade);
            poreShade += weight * shade;
        }
        bool owner = weight > .5;
        vec4 color = wpLiquidKernel(domain + warp, gx, gy, rect, min(.18, B * f / max(.1, v)), owner ? amount * dominant : 0.0);
        if (owner && detailFade > .001) {
            vec2 scale = vec2(1.37, 1.25);
            vec4 fine = wpLiquidRead(micro, gx * scale, gy * scale, rect);
            color = mix(color, fine, .17 * detailFade * (1.0 - .28 * fast));
        }
        if (motion < 1.0) color = mix(wpLiquidRead(vec2(U, f * T + cap), gx, gy, rect), color, motion);
        sampleSum += weight * color;
    }
    flw_sampleColor = sampleSum;
    vec4 base = flw_vertexColor * sampleSum;
    vec3 foamRgb = slideLiquidFoam.rgb;
    if (style == 1) {
        vec3 rock = mix(base.rgb, vec3(.28, .075, .035), effects.x * sideGain * motion);
        flw_fragColor = vec4(mix(rock, foamRgb, .42 * effects.z * sideGain * motion), base.a * transmission);
        return;
    }
    vec2 gains = vec2(.35, .32);
    if (style == 0) gains = vec2(1.0);
    if (style == 2) gains = vec2(.18, .42);
    if (style == 3) gains = vec2(.28, .25);
    if (style == 4) gains = vec2(.60, .85);
    float spray = face == 0 ? .075 * slideLiquidFlow.w * rush : 0.0;
    float foam = clamp((effects.x + effects.y + spray) * gains.x, 0.0, .83) * sideGain * motion;
    if (water && face == 0 && fleckFootprint < .60 && nearWeight > 0.0) {
        float flecks = wpWaterFlecks(U, T-clock, fleckFootprint);
        foam += (1.0-foam) * flecks * (.48 + .16*rush) * (1.0-.5*lip) * nearWeight * motion;
    }
    float glint = effects.z * gains.y * sideGain * motion * transmission;
    vec3 rgb = base.rgb;
    float alpha = base.a;
    if (water) {
        float D = min(1.0, depth + (face == 2 ? .18 : 0.0));
        rgb *= mix(vec3(1.0), mix(vec3(1.07, 1.055, 1.025), vec3(.83, .94, 1.015), D), motion);
        rgb = mix(rgb, vec3(.51, .89, .98), .055 * (1.0 - D) * motion);
        rgb = mix(rgb, foamRgb, effects.w * motion * transmission);
        alpha *= mix(1.0, mix(.95, 1.045, D), motion);
    }
    vec3 froth = clamp(foamRgb * (.97 + .13 * poreShade), 0.0, 1.0);
    rgb = mix(mix(rgb, foamRgb, glint), froth, foam);
    float feather = face == 0 ? mix(1.0 - .22 * motion, 1.0, smoothstep(0.0, .042 + aa, d)) : 1.0;
    flw_fragColor = vec4(rgb, clamp(alpha * feather + .17 * foam + .04 * glint, 0.0, .98) * transmission);
}
