out vec4 flw_tubeSprite;
out vec3 flw_tubeTex;
out vec4 flw_tubeFlags;
out vec4 flw_tubeExtra;

const float BASE_WALL = 0.1;

float arcLenTo(float v, vec3 c0, vec3 c1, vec3 c2, vec3 c3) {
    float sum = 0.0;
    for (int i = 0; i < 8; i++) {
        float t0 = v * float(i) / 8.0;
        float t1 = v * float(i + 1) / 8.0;
        float m0 = 1.0 - t0;
        float m1 = 1.0 - t1;
        vec3 d0 = 3.0 * m0 * m0 * (c1 - c0) + 6.0 * m0 * t0 * (c2 - c1) + 3.0 * t0 * t0 * (c3 - c2);
        vec3 d1 = 3.0 * m1 * m1 * (c1 - c0) + 6.0 * m1 * t1 * (c2 - c1) + 3.0 * t1 * t1 * (c3 - c2);
        sum += (length(d0) + length(d1)) * 0.5 * (t1 - t0);
    }
    return sum;
}

// nine-slice folds mirrored from waterslide_tube.frag for the shaderpack vertex path
float sliceCoordPx(float xBlocks, float texPx, float border) {
    float centerW = texPx - 2.0 * border;
    if (centerW < 1.0) return fract(xBlocks) * texPx;
    return border + mod(xBlocks * texPx - border, centerW);
}

float sliceAtlas(float xBlocks, float texPx, float border, float s0, float s1) {
    return s0 + (sliceCoordPx(xBlocks, texPx, border) / texPx) * (s1 - s0);
}

float wallUAtlas(float uBlocks, float texPx, float border, float s0, float s1, float su0, float su1) {
    float bBlocks = border / texPx;
    float p;
    if (border >= 0.5 && su1 - su0 > 2.0 * bBlocks) {
        if (uBlocks >= su0 && uBlocks < su0 + bBlocks) {
            p = (uBlocks - su0) / bBlocks * border;
        } else if (uBlocks > su1 - bBlocks && uBlocks <= su1) {
            p = texPx - border + (uBlocks - (su1 - bBlocks)) / bBlocks * border;
        } else {
            p = sliceCoordPx(uBlocks, texPx, border);
        }
    } else {
        p = sliceCoordPx(uBlocks, texPx, border);
    }
    return s0 + (p / texPx) * (s1 - s0);
}

float wallVAtlas(float vBlocks, float texPx, float border, float s0, float s1, float v0, float v1) {
    float bBlocks = border / texPx;
    float p;
    if (border >= 0.5 && v1 - v0 > 2.0 * bBlocks) {
        if (vBlocks >= v0 && vBlocks < v0 + bBlocks) {
            p = (vBlocks - v0) / bBlocks * border;
        } else if (vBlocks > v1 - bBlocks && vBlocks <= v1) {
            p = texPx - border + (vBlocks - (v1 - bBlocks)) / bBlocks * border;
        } else {
            p = sliceCoordPx(vBlocks, texPx, border);
        }
    } else {
        p = sliceCoordPx(vBlocks, texPx, border);
    }
    return s0 + (p / texPx) * (s1 - s0);
}

void flw_instanceVertex(in FlwInstance i) {
    vec3 lp = flw_vertexPos.xyz;
    vec3 ln = flw_vertexNormal;
    if (i.mirror < 0.0) {
        lp.x = -lp.x;
        ln.x = -ln.x;
    }

    float spriteU0 = i.spriteU0;
    float spriteU1 = i.spriteU1;
    float spriteV0 = i.spriteV0;
    float spriteV1 = i.spriteV1;
    float isWater = i.isWater;
    float texW = max(i.texW, 1.0);
    float texH = max(i.texH, 1.0);
    float borderPx = max(i.borderPx, 0.0);
    float boundaryFactor = 1.0;
    flw_tubeSprite = vec4(spriteU0, spriteU1, spriteV0, spriteV1);
    flw_tubeTex = vec3(texW, texH, borderPx);

    float t = clamp(lp.z * 2.0, 0.0, 1.0);

    vec3 chord = i.currSpine - i.prevSpine;
    float chordLen = length(chord);
    float handle = chordLen / 3.0;
    vec3 c0 = i.prevSpine;
    vec3 c1 = i.prevSpine + i.prevTangent * handle;
    vec3 c2 = i.currSpine - i.currTangent * handle;
    vec3 c3 = i.currSpine;
    float omt = 1.0 - t;
    float omt2 = omt * omt;
    float t2 = t * t;
    vec3 spine = (omt2 * omt) * c0 + (3.0 * omt2 * t) * c1 + (3.0 * omt * t2) * c2 + (t2 * t) * c3;
    vec3 derivative = (3.0 * omt2) * (c1 - c0) + (6.0 * omt * t) * (c2 - c1) + (3.0 * t2) * (c3 - c2);

    float dLenSq = dot(derivative, derivative);
    vec3 tangent;
    // Shared shell/rim endpoints use the supplied axes exactly. Subtracting
    // two far-away control points loses the short handle of a cap instance.
    if (t == 0.0 || t == 1.0) {
        tangent = normalize(t == 0.0 ? i.prevTangent : i.currTangent);
    } else if (dLenSq > 1e-12) {
        tangent = derivative * inversesqrt(dLenSq);
    } else {
        float chordLenSq = dot(chord, chord);
        tangent = chordLenSq > 1e-12 ? chord * inversesqrt(chordLenSq) : vec3(0.0, 0.0, 1.0);
    }

    vec3 latLin = mix(i.prevLateral, i.currLateral, t);
    vec3 latPerp = latLin - tangent * dot(latLin, tangent);
    float latLenSq = dot(latPerp, latPerp);
    vec3 lateral;
    if (latLenSq > 1e-12) {
        lateral = latPerp * inversesqrt(latLenSq);
    } else {
        vec3 fallback = abs(tangent.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        vec3 fb = fallback - tangent * dot(fallback, tangent);
        lateral = normalize(fb);
    }
    vec3 faceUp = normalize(cross(tangent, lateral));

    float radius = max(mix(i.prevRadius, i.currRadius, t), 0.001);
    float isCap = abs(ln.z) > 0.5 ? 1.0 : 0.0;
    bool sideWall = isCap < 0.5 && abs(ln.z) > 0.2;
    flw_tubeFlags = vec4(isWater, boundaryFactor, isCap, i.waterTileSpan);
    vec3 worldPos;
    {
        float radial;
        bool inner = sideWall ? ln.z > 0.0 : dot(lp.xy, ln.xy) < 0.0;
        radial = inner ? max(radius - BASE_WALL, 0.001)
                       : max(radius + (i.wallThickness - BASE_WALL), 0.001);
        worldPos = spine + lp.x * lateral * radial + lp.y * faceUp * radial;
        if (flw_vertexTexCoord.x < 0.0) {
            // wall shells pass RAW world-arc block coordinates (arc x bake radius, one constant
            // per curve, so no per-frame radius steps can spiral the seams). v encodes the
            // element: shells carry the frame parameter, fins carry -z, caps carry -(ringArc+2).
            // The fragment shader folds into exact one-block tiles - folding here would shear
            // every quad that crosses a tile boundary
            float vRaw = flw_vertexTexCoord.y;
            float vBlocks;
            if (vRaw < -1.5) {
                // cap ring: v is the arc along the ring, u spans the wall thickness
                vBlocks = -vRaw - 2.0;
                flw_tubeFlags.y = 2.0;
            } else {
                vBlocks = i.arcBase + arcLenTo(t, c0, c1, c2, c3);
                if (sideWall) flw_tubeFlags.y = 2.0;
            }
            float uBlocks = -flw_vertexTexCoord.x - 1.0;
            if (i.waterAtlasUV > 0.5) {
                // shaderpacks sample the vertex uv directly, bypassing our fragment fold:
                // fold here for them with the SAME nine-slice logic (seamless center band,
                // real border strips at sector edges and curve mouths) so the packed and
                // unpacked looks match
                bool shell = !sideWall && i.waterTileSpan < 1.5;
                float u;
                float v;
                if (shell) {
                    u = wallUAtlas(uBlocks, i.texW, i.borderPx, spriteU0, spriteU1,
                        i.sectorU0, i.sectorU1);
                    v = wallVAtlas(vBlocks, i.texH, i.borderPx, spriteV0, spriteV1,
                        i.arcBase, i.downstreamMix);
                } else {
                    u = sliceAtlas(uBlocks, i.texW, i.borderPx, spriteU0, spriteU1);
                    v = sliceAtlas(vBlocks, i.texH, i.borderPx, spriteV0, spriteV1);
                }
                flw_vertexTexCoord = vec2(u, v);
            } else {
                flw_vertexTexCoord = vec2(-uBlocks, vBlocks);
                // glass walls keep the (vUp, totalArc) pair in xy; opaque walls carry their
                // sector's ring-arc bounds plus the curve's world v range for border bands
                flw_tubeExtra = i.waterTileSpan > 1.5
                    ? vec4(0.0, i.downstreamMix, 0.0, 0.0)
                    : vec4(i.sectorU0, i.sectorU1, i.arcBase, i.downstreamMix);
            }
        }
    }
    flw_vertexPos = vec4(worldPos, 1.0);

    if (isWater < 0.5 && isCap > 0.5) {
        flw_vertexNormal = ln.z > 0.0 ? i.currTangent : -i.prevTangent;
    } else {
        mat3 frame = mat3(lateral, faceUp, tangent);
        // The inner/outer side marker is not part of the lighting normal.
        vec3 nrm = sideWall
            ? vec3(normalize(ln.xy), 0.0)
            : ln;
        flw_vertexNormal = frame * nrm;
    }

    flw_vertexColor = i.color;
    flw_vertexOverlay = i.overlay;
    // Only interpolate along the spine. Each facet retains its own normal.
    flw_vertexLight = mix(vec2(i.light), vec2(i.endLight), t) / 256.0;
}
