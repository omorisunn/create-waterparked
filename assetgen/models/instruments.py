"""Regenerate the mechanical instruments. Run from the repository root."""
from math import pi, cos, sin, tan
from mesh import add, mul, ASSET, BLOCK, NS, X, Y, Mesh, materials, model

HERE = BLOCK / "instrument"
LIBRARY = HERE / "mount.mtl"
STATION = NS + "block/instrument/"
PALETTE = {
    "iron": "create:block/industrial_iron_block",
    "brass": "create:block/brass_block",
    "zinc": "create:block/andesite_block",
    "timber": "create:block/andesite_casing",
    "wood": "create:block/brass_casing",
    "copper": "create:block/copper_underside",
    "gear": "create:block/gearbox_top",
    "shaft": "create:block/axis",
    "plug": "create:block/axis_top",
    "inset": STATION + "trim",
    "drum": STATION + "brake_drum",
    "bell": STATION + "bell_metal",
    "socket": STATION + "socket",
    "plate": STATION + "plate",
    "oak": STATION + "cap",
    "digits": STATION + "digits",
    "relay": STATION + "relay",
    "quartz": "create:block/diodes/amethyst_diode_base",
}


def axial(p):
    # Design with a left-to-right shaft. Export along +Z, as Create's shaft renderer does.
    x, y, z = p
    return (16-z, y, x)


def axle(m):
    m.box((0,6,6), (16,10,10), "shaft", sides={"e":"plug","w":"plug"})
    # The shaft sprite is a four-pixel column running vertically.
    for i, (mat, pts, uv) in enumerate(m.faces):
        if mat == "shaft":
            m.faces[i] = (mat, pts, [(16-v,u) for u,v in uv])


def speedometer(m, parts):
    # Rectangular case, one marked dial, redstone output on the rear face.
    m.box((2,2,2),(14,14,14),"socket",sides={"n":"plate","s":"plate","u":"oak","d":None})
    m.box((1,1,1),(15,2,15),"iron",sides={"u":"zinc","d":"gear"})
    m.box((3,3,1.25),(13,13,2),"iron",sides={"n":"face","s":None})
    m.box((6,6,14),(10,10,15),"iron",sides={"s":("face",(2,2)),"n":None})
    arm = parts["hand"] = Mesh()
    arm.box((7.5,7.75,.75),(8.5,11.875,1.25),"inset",at=(.5,4),sides={"d":None,"s":None})
    arm.box((7.375,7.375,.5),(8.625,8.625,1.375),"iron",sides={"n":"brass","s":None})


def bell(m, parts):
    # The cheeks carry the axle. The moving bell and the clapper are clear of them at full swing.
    for x in (1.5,12.5):
        m.box((x,5.5,5),(x+2,12,11),"iron",sides={"n":("face",(2,5)), "u":None})
    m.box((1,12,5),(15,14,11),"timber",sides={"n":("face",(8,14)),"u":"zinc","s":"zinc"})
    shell = parts["bell"] = Mesh()
    shell.box((4,5,4),(12,11,12),"bell",at=(8,7),sides={"u":"brass","d":None})
    shell.ring((8,4,8),Y,1,5,"bell",taper=4,count=4,at=(8,10.75))
    shell.box((3,2,3),(13,4,13),"bell",at=(8,13),sides={"u":None,"d":("iron",(8,8))})
    shell.box((7,1,7),(9,2,9),"copper",sides={"u":None})


def brake(m, parts):
    # A window through a square transmission case. Wear strips are part of the drum artwork.
    for x in (2,11):
        outside, inside = ("w","e") if x == 2 else ("e","w")
        m.box((x,2,2),(x+3,14,14),"iron",
              sides={outside:"socket", inside:"gear", "n":("face",(1.5,8)), "u":None,"d":None})
    for y in (1,14):
        m.box((1,y,1),(15,y+1,15),"zinc",
              sides={"n":("face",(8,15.5)), "s":("face",(8,15.5)),
                     "u":"timber" if y == 14 else "iron","d":"iron"})
    m.box((5,2,12.75),(11,14,14),"iron",sides={"s":"wood","n":("face",(11,8)),
                                            "w":None,"e":None,"u":None,"d":None})
    # Radial clearance at 45 degrees is 6 - sqrt(2)*3.25 pixels.
    drum = parts["drum"] = Mesh()
    drum.box((5,4.75,4.75),(11,11.25,11.25),"drum",sides={"w":None,"e":None})


def detector(m, parts):
    # One observation window on a closed wooden case, with a passenger indicator on top.
    m.box((2,2,2),(14,14,14),"socket",sides={"n":"face","s":"plate","u":"oak","d":None})
    m.box((1,1,1),(15,2,15),"iron",sides={"u":"copper"})
    slider = parts["pin"] = Mesh()
    slider.box((6.5,13,6.5),(9.5,15,9.5),"copper",sides={"u":"brass","d":None})


def divider(m, parts):
    # Shaded display slats form a single aperture. Only one facet of each wheel shows at rest.
    for left in (True, False):
        x = 2 if left else 12
        outside = "w" if left else "e"
        m.box((x,2,2),(x+2,14,14),"iron",sides={outside:"socket","n":("face",(1,8))})
    for y in (1,10):
        m.box((1.9375,y,1.125),(14.0625,y+5,14.875),"iron",
              sides={"n":("face",(8,3.5 if y==10 else 12.5)),
                     "u":"timber" if y==10 else "iron","d":"iron"})
    m.box((4,6,14.625),(12,10,14.875),None,sides={"s":"wood","n":"iron"})
    for key, x in (("tens",4),("units",8)):
        drum = parts[key] = Mesh()
        radius = 2 / tan(pi/10)
        for i in range(10):
            t = 2*pi*i/10
            v = (0,sin(t),-cos(t))
            u = (0,cos(t),sin(t))
            c = add((x+2,8,8),mul(v,radius))
            points = [add(c,add(mul(X,a),mul(u,b))) for a,b in ((2,2),(-2,2),(-2,-2),(2,-2))]
            drum.face(points,"digits",v,center=(2+(i%4)*4,2+(i//4)*5))


def timer(m, parts):
    # A low relay: the rotating escapement sits on a flat plate above the through shaft.
    m.box((2,4,2),(14,12,14),"socket",sides={"n":("face",(8,10)),"u":None,"d":None,"s":"wood"})
    m.box((1,3,1),(15,4,15),"iron",sides={"u":"zinc"})
    m.box((1,12,1),(15,13,15),"quartz",sides={"u":("relay",(8,8))})
    m.box((7,13,2),(9,15,4),"face",at=(2,1),sides={"d":None})
    plate = parts["glass"] = Mesh()
    # Full revolutions clear the signal stud by half a pixel.
    plate.box((5.5,13,5.5),(10.5,14,10.5),"iron",sides={"u":("relay",(8.5,8.5)),"d":None})


def build(name, draw):
    m, extras = Mesh(), {}
    draw(m, extras)
    # Geometry is shared by the lit and unlit body and by the inventory assembly.
    f = HERE / (name + ".obj")
    m.write(f,LIBRARY,axial)
    children = {"housing":{"parent":STATION+name}, "axle":{"parent":STATION+"axle"}}
    for suffix in ("","_on"):
        part = name + suffix
        textures = dict(PALETTE, face=STATION+part)
        model(HERE/(part+".json"),m.descriptor(f,textures,"#iron"))
    for key, mesh in extras.items():
        part = name + "_" + key
        obj = HERE / (part+".obj")
        mesh.write(obj,LIBRARY,axial)
        model(HERE/(part+".json"),mesh.descriptor(obj,PALETTE,PALETTE["iron"]))
        children[key] = {"parent":STATION + part}
    states = {}
    for axis,rot in (("x",{"y":270}),("y",{"x":90,"y":270}),("z",{})):
        for on,suffix in (("true","_on"),("false","")):
            states[f"axis={axis},powered={on}"] = dict(rot,model=STATION+name+suffix)
    model(ASSET / "blockstates" / (name+"_attachment.json"),{"variants":states})
    model(ASSET / "models/item" / (name+"_attachment.json"),{
        "parent":"minecraft:block/block","loader":"neoforge:composite",
        "textures":{"particle":PALETTE["iron"]}, "children":children,
        "display":{"gui":{"rotation":[30,225,0],"scale":[.65,.65,.65]}}
    })


DESIGNS = {"slide_speedometer":speedometer,"slide_brake":brake,"slide_bell":bell,
           "raft_detector":detector,"passage_divider":divider,"dispatch_timer":timer}


if __name__ == "__main__":
    HERE.mkdir(exist_ok=True)
    materials(LIBRARY, [*PALETTE, "face"])
    m = Mesh()
    axle(m)
    path = HERE / "axle.obj"
    m.write(path, LIBRARY, axial)
    model(path.with_suffix(".json"),m.descriptor(path,PALETTE,PALETTE["shaft"]))
    for name, draw in DESIGNS.items():
        build(name, draw)
