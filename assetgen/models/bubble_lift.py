"""Bake the stacked Bubble Lift housing, impeller and horizontal cogwheel.

Run python -B assetgen/models/bubble_lift.py. All four sizes share a 4 px
slot and a 3 px wheel, as on Create's Mechanical Mixer. The rotor and the cog
are one moving mesh. Model units are pixels, including in a micro host.
"""
from math import ceil, dist, pi, sqrt, tan
from mesh import BLOCK, NS, Y, Z, number, rotate

# Top-left corners of the painted panels on the existing 256px pool atlas.
# Each row describes body, rim, then the five faces of the impeller assembly.
PANELS = (
    ((1,1),(14,1),(27,1),(40,1), (53,1),(66,1),(69,1),(82,1),(95,1),(108,1),
     (121,1),(132,1),(143,1), (146,1),(150,1),(154,1),(158,1),(163,1)),
    ((167,1),(185,1),(203,1),(221,1), (239,1),(82,4),(53,7),(86,7),(104,7),(122,7),
     (150,6),(239,9),(71,7), (75,7),(1,10),(7,10),(12,10),(18,10)),
    ((164,13),(122,14),(23,15),(75,15), (198,19),(7,14),(156,25),(109,26),(190,27),(109,31),
     (224,27),(143,33),(12,14), (57,15),(65,21),(1,22),(1,26),(57,23)),
    ((171,35),(109,41),(159,47),(1,49), (51,49),(221,35),(101,53),(51,57),(101,61),(51,63),
     (209,47),(209,55),(251,35), (209,63),(219,63),(229,63),(229,67),(51,69)),
)


# Real Create sprites. Keep the recessed wood on the solid top strip of the
# encased wheel texture, well above its transparent central band.
ROOT = (5,2,'core')
TIP = (14,16)
FLANK = (11,4)
CROWN = (14,12)


class Part:
    def __init__(self, span):
        self.radius = 8*max(1,span)
        self.scale = 2/3 if span == 0 else 1
        self.panels = PANELS[span]
        self.vertices, self.coords, self.groups = {}, {}, {}

    def face(self, pts, patch, uv=None):
        paint = isinstance(patch, int)
        mat = 'paint' if paint else ('cog' if len(patch) == 2 else patch[2])
        size = {'paint':256, 'cog':32, 'core':16}[mat]
        ax, ay = self.panels[patch] if paint else patch[:2]
        if uv is None:
            w, h = dist(pts[1],pts[2]), dist(pts[0],pts[1])
            uv = [(0,h), (0,0), (w,0), (w,h)]
            if patch == CROWN:
                # The tooth crown runs lengthwise along Create's 3 px strip.
                uv = [(v,u) for u,v in uv]
        # Integer atlas rectangles, centred on any fractional edge.
        w = max(u for u,v in uv)*self.scale
        h = max(v for u,v in uv)*self.scale
        if patch in (2,6):
            ax += (2*self.radius*self.scale-w)/2
            if patch == 2:
                ay += (2*self.radius*self.scale-h)/2
        ax += (ceil(w-1e-8)-w)/2
        ay += (ceil(h-1e-8)-h)/2
        ids = []
        for p, (u,v) in zip(pts,uv):
            point = tuple(number(t/16) for t in p)
            tex = number((u*self.scale+ax)/size), number((v*self.scale+ay)/size)
            vi = self.vertices.setdefault(point, len(self.vertices)+1)
            ti = self.coords.setdefault(tex, len(self.coords)+1)
            ids.append(f'{vi}/{ti}')
        self.groups.setdefault(mat, []).append('f ' + ' '.join(ids))

    def box(self, lo, hi, sides, transform=None):
        x,y,z = lo
        X,V,W = hi
        points = [(x,y,z),(x,V,z),(X,V,z),(X,y,z),(X,V,W),(X,y,W),(x,V,W),(x,y,W)]
        if transform:
            points = [transform(p) for p in points]
        for indices,patch in zip(('0123','3245','5467','7610','1642','3570'),sides,strict=True):
            if patch is not None:
                self.face([points[int(i)] for i in indices],patch)

    def write(self, path):
        rows = ['mtllib '+NS+'models/block/parkwork/fixture.mtl']
        rows += ['v '+' '.join(p) for p in self.vertices]
        rows += ['vt '+' '.join(p) for p in self.coords]
        for material, faces in self.groups.items():
            rows.append('usemtl ' + material)
            rows.extend(faces)
        path.write_text('\n'.join(rows)+'\n', encoding='utf-8')


def plates(span, radius):
    part = Part(span)
    lo,hi = 8-radius,8+radius
    lip = span+1 if span else 1.5
    a,b = lo+lip,hi-lip
    # Close both exposed undersides. Only the annular impeller recess is open.
    part.box((lo,0,lo),(hi,6,hi), (8,8,8,8,2,3))
    part.box((lo,10,lo),(hi,11,hi), (None,None,None,None,None,2))
    part.box((a,10,a),(b,11,b), (None,None,None,None,2,None))
    part.box((lo,10,lo),(hi,16,a), (4,5,None,5,7,None))
    part.box((lo,10,b),(hi,16,hi), (None,5,8,5,9,None))
    part.box((lo,10,a),(a,16,b), (None,None,None,11,12,None))
    part.box((b,10,a),(hi,16,b), (None,11,None,None,12,None))
    part.box((a,11,lo),(b,16,a), (None,None,6,None,None,None))
    part.box((a,11,b),(b,16,hi), (6,None,None,None,None,None))
    part.box((lo,11,a),(a,16,b), (None,10,None,None,None,None))
    part.box((b,11,a),(hi,16,b), (None,None,None,10,None,None))
    return part


def impeller(part, span):
    hub = span+1 if span else 1.5
    tip = (6,5.5,12,19)[span]
    y = (14.2,14,13.6,13.2)[span]
    part.box((8-hub,11,8-hub),(8+hub,15.5,8+hub),(13,13,13,13,14,None))
    for quadrant in range(4):
        def blade(p):
            tilted = rotate(p,(8,y,8),Z,pi/8)
            return rotate(tilted,(8,y,8),Y,-quadrant*pi/2)
        part.box((8.5-hub,y-.75,8-tip),(7.5+hub,y+.75,8-hub),
                 (15,16,None,16,17,17),blade)


def cog(part, radius):
    # Keep one tooth per 2*pi px of circumference. The outside corners,
    # not just the tooth centres, fit within the housing's swept diameter.
    count = radius
    # Deep, open tooth spaces are still readable through the 4 px slot.
    root = radius-3.75
    shaft = root-1.5
    half_tooth = 1.125 if radius == 8 else 1.375
    half = tan(pi/count)
    # Keep the rim off the end caps of adjacent shafts, including in the
    # scaled micro model where a model pixel only spans a third of a pixel.
    clearance = .125 if part.scale == 1 else .25
    tip = sqrt((radius-clearance)**2-half_tooth**2)
    for tooth in range(count):
        def point(p):
            return rotate(p,(8,8,8),Y,-tooth*2*pi/count)
        def wall(r, bottom, top, patch):
            s = r*half
            part.box((8-s,bottom,8-r),(8+s,top,8), (patch,None,None,None,None,None),point)

        wall(shaft,6,10,ROOT)
        wall(root,6.5,9.5,ROOT)
        # Both cheeks are true trapezoids. Project in the wheel's own plane.
        for level in (6.5,9.5):
            edge = [(-root*half,root),(-shaft*half,shaft),(shaft*half,shaft),(root*half,root)]
            if level == 6.5:
                edge.reverse()
            part.face([point((8+x,level,8-r)) for x,r in edge],ROOT,
                      [(x+root*half,r-shaft) for x,r in edge])
        part.box((8-half_tooth,6.5,8-tip),(8+half_tooth,9.5,8-root),
                 (TIP,FLANK,None,FLANK,CROWN,CROWN),point)


def generate(root):
    for span, name in enumerate(('micro/bubble_lift','parkwork/bubble_lift_medium',
                                 'parkwork/bubble_lift_large','parkwork/bubble_lift_jumbo')):
        radius = max(1,span)*8
        plates(span,radius).write(root/(name+'.obj'))
        moving = Part(span)
        impeller(moving,span)
        cog(moving,radius)
        moving.write(root/(name+'_moving.obj'))


if __name__ == '__main__':
    generate(BLOCK)
