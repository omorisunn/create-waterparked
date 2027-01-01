"""Generate the four wall heads from the project root. RefillSprites.java paints the two atlases."""
from mesh import ASSET, BLOCK, NS, model

SIZES = {"micro": 1, "medium": 2, "large": 3, "jumbo": 5}
HOUSING = "slide_refill/housing"


def cube(label, a, b, pixel, textures, density=1):
    x, y, z = (q-p for p,q in zip(a,b))
    faces = {}
    for side in ("north","east","south","west","up","down"):
        if side not in textures and "*" not in textures:
            continue
        part = textures.get(side, textures.get("*"))
        if part is None:
            continue
        texture,u,v = part
        w,h = (x,z) if side in ("up","down") else (z if side in ("east","west") else x, y)
        us = [u, v, u+w*density, v+h*density]
        assert all(c == int(c) and 0 <= c <= 16/pixel for c in us), (label,side,us)
        faces[side] = {"texture":"#"+texture,"uv":[c*pixel for c in us]}
    return {"name":label,"from":list(a),"to":list(b),"faces":faces}


def housing():
    """Z is the through shaft. Both 10 px socket faces lie inside the copper rim."""
    case = cube("Reservoir",(3,3,3),(13,13,13),1,
                {"*":("port",0,0),"north":None,"south":None})
    elements=[case]
    for start,face in [(1,"north"),(13,"south")]:
        # Rotate the short UV axis onto the 2 px collar thickness.
        sides = {s:{"texture":"#port","uv":[0,12,10,14],**(
            {"rotation":90} if s in ("east","west") else {})} for s in ("up","down","east","west")}
        sides[face]={"texture":"#bearing","uv":[3,3,13,13]}
        elements.append({"name":"Shaft collar","from":[3,3,start],"to":[13,13,start+2],"faces":sides})
    model(BLOCK/(HOUSING+".json"),{"parent":"minecraft:block/block",
        "textures":{"particle":"#port","bearing":"create:block/gearbox"},"elements":elements})


def nozzle(size,n):
    micro = n==1
    px = 2 if micro else 1
    parts = []
    def add(name,a,b,faces):
        parts.append(cube(name,a,b,.5,faces,px))
    # Paint each port with a recessed water pocket. RefillSize.outlet()
    # uses the exact same centres as the geometry.
    gap = 4 if n==2 else 5
    centers = [8+(i-(n-1)/2)*gap for i in range(n)]
    height = .5 if micro else 1
    for i,c in enumerate(centers):
        add("Brass outlet "+str(i+1),(6,0,c-2),(10,height,c+2),
            {"*":("face",12 if micro else 20,16),"up":None,
             "down":("face",4 if micro else 0,16)})
    length = {1:6,2:10,3:16,5:26}[n]
    width = 6 if micro else 8
    half = length/2
    # Split the long rail at a texel boundary. Never stretch one 16 px
    # tile across a channel longer than a block.
    strips = [(8-half,8),(8,8+half)] if length>16 else [(8-half,8+half)]
    for j,(z0,z1) in enumerate(strips):
        for name,y0,y1,tex in [("Liner",height,2*height,16),("Copper feed",2*height,4*height,0)]:
            side=("face",tex,24 if tex==0 else 28)
            paint={"*":side,"down":("face",16,0) if tex else None,
                   "up":("face",0,0) if not tex else None}
            if j: paint["north"]=None
            if j+1<len(strips): paint["south"]=None
            add(name,(8-width/2,y0,z0),(8+width/2,y1,z1),paint)
    # This stem meets the hose drawn by PortProvider outside the wall.
    add("Intake",(6,4*height,6),(10,4*height+4,10),
        {"*":("face",24,16),"down":None,"up":("face",16,0)})
    return {"parent":"minecraft:block/block","textures":{"face":NS+"block/slide_refill/manifold",
            "particle":"create:block/copper_casing"},"elements":parts}


def build(size,count):
    key = "slide_refill_"+size+"_attachment"
    root=NS+"block/"+key
    model(BLOCK/key/"nozzle.json",nozzle(size,count))
    model(BLOCK/key/"block.json",{"parent":NS+"block/"+HOUSING,"textures":{"port":root}})
    states = {f"axis={axis}":dict(rot,model=root+"/block")
              for axis,rot in (("x",{"y":270}),("y",{"x":90,"y":270}),("z",{}))}
    model(ASSET/"blockstates"/(key+".json"),{"variants":states})
    scale={1:1.35,2:1.02,3:.78,5:.54}[count]
    model(ASSET/"models/item"/(key+".json"),{"parent":root+"/nozzle",
          "display":{"gui":{"rotation":[140,215,0],"translation":[0,-4*scale,0],"scale":[scale]*3},
                     "fixed":{"rotation":[90,0,0],"scale":[min(1,scale)]*3}}})


if __name__=="__main__":
    housing()
    for size,n in SIZES.items():
        build(size,n)
