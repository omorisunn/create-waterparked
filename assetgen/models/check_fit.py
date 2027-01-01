"""Catch overlapping surfaces that would flicker when rendered at a distance."""
from collections import defaultdict
from itertools import combinations
from mesh import cross, dot, unit, sub, Mesh


def overlaps(a,b,normal):
    for shape in (a,b):
        for i,v in enumerate(shape):
            axis = unit(cross(sub(v, shape[i-1]), normal))
            u = [dot(p,axis) for p in a]
            v = [dot(p,axis) for p in b]
            if min(max(u),max(v)) - max(min(u),min(v)) < 1e-4:
                return False
    return True


def planar_intersections(model):
    planes = defaultdict(list)
    for mat, pts, _ in model.faces:
        normal = unit(cross(sub(pts[1], pts[0]),sub(pts[2],pts[0])))
        key = tuple(round(x,5) for x in (*normal,dot(normal,pts[0])))
        planes[key].append((mat, pts))
    for key, sides in planes.items():
        for (a, p), (b, q) in combinations(sides, 2):
            if overlaps(p,q,key[:3]):
                yield a, b, key, p[0], q[0]


if __name__=="__main__":
    import instruments
    for maker in instruments.DESIGNS.values():
        body, moving = Mesh(), {}
        maker(body, moving)
        for m in moving.values():
            body.faces.extend(m.faces)
        issues = list(planar_intersections(body))
        print(maker.__name__,len(body.faces),"faces,",len(issues),"coincident pairs")
        for pair in issues[:15]:
            print("   ",*pair)
        outside = [p for _,pts,_ in body.faces for p in pts if min(p)<-1e-6 or max(p)>16.000001]
        if outside:
            print("Out of bounds",len(outside),outside[:3])
