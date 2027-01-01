"""Small, dependency-free mesh writer for block models.

Use model pixels (16 per block) everywhere, including the texture origin. Geometry
may be freely rotated. A planar quad is unwrapped in its own tangent plane, so
bevels, rings and slopes have the same pixel size as axis-aligned surfaces.
"""
import json
from math import cos, sin, sqrt, pi
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "src/main/resources/assets/create_waterparked"
NS = "create_waterparked:"
BLOCK = ASSET / "models/block"
X, Y, Z = (1, 0, 0), (0, 1, 0), (0, 0, 1)
O = (0, 0, 0)


def add(u, v):
    return tuple(a + b for a, b in zip(u, v))


def sub(u, v):
    return tuple(a - b for a, b in zip(u, v))


def mul(u, k):
    return tuple(a * k for a in u)


def dot(u, v):
    return sum(a * b for a, b in zip(u, v))


def cross(u, v):
    x, y, z = u
    a, b, c = v
    return (y*c - z*b, z*a - x*c, x*b - y*a)


def unit(v):
    return mul(v, 1 / sqrt(dot(v, v)))


def rotate(point, origin, axis, angle):
    vector = sub(point, origin)
    c, s = cos(angle), sin(angle)
    p = add(mul(vector, c), mul(cross(axis, vector), s))
    return add(add(p, mul(axis, (1-c)*dot(axis, vector))), origin)


def model(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(content, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def number(value):
    return f"{round(value, 7):.7f}".rstrip('0').rstrip('.') if abs(value) >= 5e-8 else "0"


def materials(path, names):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(f"newmtl {name}\nKa 0 0 0\nKd 1 1 1\nmap_Kd #{name}\n"
                              for name in sorted(names)), encoding="utf-8")


class Mesh:
    def __init__(self):
        self.faces = []

    def face(self, vertices, material, normal, *, top=None, uv=None, center=(8, 8)):
        """Emit a single planar face, oriented toward normal. UV coordinates start at the top left."""
        points = list(vertices)
        if not material:
            return
        if len(points) not in (3, 4):
            raise ValueError("Split larger polygons before exporting a model")
        plane = unit(cross(sub(points[1], points[0]), sub(points[2], points[0])))
        if uv is None:
            # First side points right unless the caller supplies a vertical.
            if top:
                right = unit(cross(top, normal))
            else:
                right = unit(sub(points[1], points[0]))
            down = unit(cross(right, unit(normal)))
            u = [dot(p, right) for p in points]
            v = [dot(p, down) for p in points]
            uv = [(x-(min(u)+max(u))/2+center[0], y-(min(v)+max(v))/2+center[1])
                  for x, y in zip(u, v)]
        uv = list(uv)
        if dot(plane, normal) < 0:
            points.reverse()
            uv.reverse()
            plane = mul(plane, -1)
        if abs(dot(plane, unit(normal)) - 1) > 1e-6:
            raise ValueError(("Projection normal does not match the face", points, normal))
        if any(abs(dot(sub(p, points[0]), plane)) > 1e-5 for p in points):
            raise ValueError(("Non-planar face", points))
        for i, p in enumerate(points):
            for j in range(i):
                delta, tex = sub(p, points[j]), sub(uv[i], uv[j])
                if abs(dot(delta, delta) - dot(tex, tex)) > 1e-4:
                    raise ValueError(("Texture must be 16 pixels per block", points, uv))
        if any(t < -1e-5 or t > 16.00001 for pair in uv for t in pair):
            raise ValueError(("UV outside sprite", material, uv))
        self.faces.append((material, points, uv))

    def box(self, low, high, texture, *, sides=None, at=(8, 8), rotation=None):
        """All six faces, with optional omissions, material patches or a true axis rotation."""
        dims = sub(high, low)
        mid = mul(add(low, high), .5)
        assert min(dims) > 0
        for name, n, top in (("n", mul(Z,-1), Y), ("e", X, Y), ("s", Z, Y),
                             ("w", mul(X,-1), Y), ("u", Y, mul(Z,-1)), ("d", mul(Y,-1), Z)):
            info = (sides or {}).get(name, texture)
            if not info:
                continue
            material, c = info if isinstance(info, tuple) else (info, at)
            right = cross(top, n)
            base = add(mid, mul(n, abs(dot(n, dims))/2))
            u = mul(right, abs(dot(right, dims))/2)
            v = mul(top, abs(dot(top, dims))/2)
            pts = [add(base, add(mul(u,a), mul(v,b))) for a,b in ((-1,1),(1,1),(1,-1),(-1,-1))]
            if rotation:
                origin, axis, angle = rotation
                pts = [rotate(p, origin, axis, angle) for p in pts]
                n = rotate(n, O, axis, angle)
            self.face(pts, material, n, center=c)

    def ring(self, origin, axis, depth, radius, material, *, start=None, end=None,
             hole=0, bore=None, taper=None, count=8, phase=None, at=(8, 8)):
        """A sleeve or solid drum. Specify the outer apothem, not the corner radius.

        Start and end caps retain one planar projection across all sectors.
        The outer wall can taper to a second apothem. Set cap or bore to None
        to omit a surface hidden by the next part.
        """
        assert depth > 0 and radius > hole >= 0
        axis = unit(axis)
        right = unit(cross(Y if abs(axis[1]) < .9 else mul(Z,-1), axis))
        up = cross(axis, right)
        step = 2*pi/count
        if phase is None:
            phase = -.5 * step
        tail = add(origin, mul(axis, depth))
        d = 1/cos(step*.5)
        tip = taper if taper is not None else radius
        assert tip > hole
        circle = [add(mul(right, cos(i*step+phase)*d), mul(up, sin(i*step+phase)*d))
                  for i in range(count)]
        for i, a in enumerate(circle):
            b = circle[(i+1) % count]
            normal = unit(add(a, b))
            outer = sub(normal, mul(axis,(tip-radius)/depth))
            self.face([add(origin,mul(a,radius)), add(origin,mul(b,radius)),
                       add(tail,mul(b,tip)), add(tail,mul(a,tip))], material, outer, center=at)
            if bore and hole > 0:
                self.face([add(origin,mul(a,hole)),add(origin,mul(b,hole)),
                           add(tail,mul(b,hole)),add(tail,mul(a,hole))], bore, mul(normal,-1), center=at)
            for mat, pos, rad, sign in ((start,origin,radius,-1),(end,tail,tip,1)):
                if not mat:
                    continue
                rows = [mul(a,rad),mul(b,rad),mul(b,hole)]
                if hole:
                    rows.append(mul(a,hole))
                self.face([add(pos,p) for p in rows], mat, mul(axis,sign),
                          uv=[(8+sign*dot(p,right),8-dot(p,up)) for p in rows])

    def write(self, path, library, transform=lambda p:p):
        """Save positive OBJ indices with no dependency on generated vertex normals."""
        def index(table, row):
            return table.setdefault(tuple(number(a/16) for a in row), len(table)+1)
        vertices, texcoords, data = {}, {}, []
        last = None
        for mat, points, uvs in self.faces:
            if mat != last:
                data.append("usemtl " + mat)
                last = mat
            data.append("f " + " ".join(f"{index(vertices,transform(p))}/{index(texcoords,t)}"
                                         for p, t in zip(points, uvs)))
        rows = ["mtllib " + NS + library.relative_to(ASSET).as_posix()]
        rows.extend("v " + " ".join(t) for t in vertices)
        rows.extend("vt " + " ".join(t) for t in texcoords)
        path.write_text("\n".join(rows + data) + "\n", encoding="utf-8")

    def descriptor(self, path, textures, particle):
        palette = {m:textures[m] for m in sorted({f[0] for f in self.faces})}
        return {"parent":"minecraft:block/block", "loader":"neoforge:obj",
                "model":NS + path.relative_to(ASSET).as_posix(), "automatic_culling":False,
                "shade_quads":True, "flip_v":False, "emissive_ambient":False,
                "textures":dict(palette, particle=particle)}
