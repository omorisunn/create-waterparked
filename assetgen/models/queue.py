"""Blockstate-compatible queue models. Keep the moving leaves inside the three-pixel jambs."""
from math import cos, pi
from mesh import BLOCK, NS, model

DIR = BLOCK / "queue"
METAL = "create:block/"
FABRIC = NS + "block/pool/queue/"
ALL = {"n":"north","s":"south","e":"east","w":"west","u":"up","d":"down"}
TEXTURES = {
    "metal":METAL+"brass_block", "foot":METAL+"industrial_iron_block",
    "iron":METAL+"andesite_block", "post":FABRIC+"post",
    "fabric":FABRIC+"red", "crest":FABRIC+"sunrise", "signal":FABRIC+"signals",
}


def box(name, a, b, material, *, sides=None, rotation=None, glow=False):
    dx,dy,dz = [round(y-x,6) for x,y in zip(a,b)]
    faces = {}
    for side, direction in ALL.items():
        info = (sides or {}).get(side,material)
        if info is None:
            continue
        w,h = (dx,dz) if side in "ud" else ((dz,dy) if side in "we" else (dx,dy))
        key, u, v = info if isinstance(info,tuple) else (info,8-w/2,8-h/2)
        uv = [round(p,6) for p in (u,v,u+w,v+h)]
        if not (0<=min(uv)<=max(uv)<=16):
            raise ValueError((name,side,uv))
        faces[direction] = {"texture":"#"+key, "uv":uv}
        if glow:
            faces[direction]["neoforge_data"] = {"block_light":13}
        if side == "d" and a[1] == 0:
            faces[direction]["cullface"]="down"
    data = {"name":name, "from":a, "to":b, "faces":faces}
    if rotation:
        data["rotation"]=rotation
    return data


def write(name, parts):
    keys = {f["texture"][1:] for e in parts for f in e["faces"].values()}
    textures = {k:TEXTURES[k] for k in sorted(keys)}
    textures["particle"] = "#metal" if "metal" in keys else "#"+sorted(keys)[0]
    model(DIR/(name+".json"),{"parent":"minecraft:block/block","textures":textures,"elements":parts})


def clasp(axis):
    return box("clasp setting",[6,15,6],[10,16,10],"metal",
               sides={"d":None,"u":("signal",8 if axis else 4,8)})


def tail(axis, sign):
    # Only the falling length of fabric tilts. Its projection ends inside the cuff and the joint.
    i = 2 if axis=="x" else 0
    mid = 8+sign*4.875
    half = 2.375/cos(pi/8)
    org = [8,9.5,8]
    org[i] = mid
    a,b = [7,8.5,7],[9,10.5,9]
    a[i],b[i] = round(mid-half,6),round(mid+half,6)
    joint_a,joint_b = [6.875,7.5,6.875],[9.125,9.75,9.125]
    joint_a[i],joint_b[i] = (0,1.25) if sign<0 else (14.75,16)
    return [box("woven rope",a,b,"fabric",
                rotation={"angle":22.5*sign*(1 if axis=="x" else -1),"axis":axis,"origin":org}),
            box("hem",joint_a,joint_b,"fabric")]


def lights(state):
    uv=("signal",4*state,12)
    return [box("lane status",[x,12,5.5],[x+3,15,10.5],None,
                sides={"n":uv,"s":uv},glow=True) for x in (0,13)]


def gate(folded):
    els=[]
    for x in (0,13):
        els.append(box("gate post",[x,0,5.5],[x+3,16,10.5],("post",5,0),
                       sides={"n":None,"s":None,"u":"metal","d":"foot"}))
        els.append(box("gate face",[x,0,5.5],[x+3,12,10.5],None,
                       sides={"n":("post",0,0),"s":("post",0,0)}))
        els.append(box("cap",[x,15,5.5],[x+3,16,10.5],None,
                       sides={"n":"metal","s":"metal"}))
        if folded:
            els.append(box("folded leaf",[x+.5,4,1.5],[x+2.5,13,6.5],"foot",
                           sides={"e":("crest",3,0),"w":("crest",8,0),"s":None}))
        else:
            u = 3 if x==0 else 8
            els.append(box("swing leaf",[u,4,7],[u+5,13,9],"foot",
                           sides={"n":("crest",11-u,0),"s":("crest",u,0),
                                  "e":None,"w":None}))
    return els if folded else els + lights(0)


if __name__=="__main__":
    pole=[
        box("cast base",[4,0,4],[12,2,12],"foot",sides={"u":"iron"}),
        box("post",[6,2,6],[10,15,10],("post",11,1),sides={"u":None,"d":None}),
        box("rope cuff",[5,9,5],[11,12,11],"fabric",sides={"u":"metal","d":"metal"})
    ]
    write("stanchion_red",pole)
    write("stanchion_item",pole+[clasp(False)]+tail("z",-1)+tail("z",1))
    write("rope_red",tail("x",-1))
    write("dial_auto",[clasp(False)])
    write("dial_axis",[clasp(True)])
    write("gate_closed",gate(False))
    write("gate_folded",gate(True))
    for k,key in enumerate(("free","waiting","powered"),1):
        write("light_"+key,lights(k))
