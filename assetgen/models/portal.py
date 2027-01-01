"""Generate the three kinetic bases. PortalSprites.java paints their 16px tiles."""
from mesh import ASSET, BLOCK, NS, model

SIDES = ("north", "east", "south", "west")
AXES = {"x": {"x": 90, "y": 90}, "y": {}, "z": {"x": 90}}
BASE = "portal_attachment"


def face(x, y, w, h, rotation=0):
    assert 0 <= x < x+w <= 16 and 0 <= y < y+h <= 16
    data = {"texture": "#case", "uv": [x, y, x+w, y+h]}
    if rotation:
        data["rotation"] = rotation
    return data


def part(name, low, high, faces):
    return {"name": name, "from": low, "to": high, "faces": faces}


def bearing(y):
    side = {key: face(10,0,2,10,90) for key in SIDES}
    side.update(up=face(0,0,10,10), down=face(0,0,10,10))
    return part("Brass bearing", [3,y,3], [13,y+2,13], side)


def tab(name, direction, x, y, w, h):
    # The front of a north-facing quad reads from east to west.
    def turn(u, v):
        for _ in range(direction):
            u, v = 16-v, u
        return u, v

    a, b = turn(12-x-w,3), turn(12-x,4)
    low = [min(a[0],b[0]), y, min(a[1],b[1])]
    high = [max(a[0],b[0]), y+h, max(a[1],b[1])]
    sides = {SIDES[direction]: face(x,21-y-h,w,h),
             SIDES[(direction+1)%4]: face(14,2,1,h),
             SIDES[direction-1]: face(15,2,1,h),
             "up": face(14,1,1,w,90 if direction%2 == 0 else 0),
             "down": face(15,1,1,w,90 if direction%2 == 0 else 0)}
    return part(name, low, high, sides)


def build(connection, tabs):
    name = BASE if connection == "unpaired" else BASE+"_"+connection
    texture = NS+"block/"+name
    body = [bearing(3), bearing(11),
            part("Socket", [4,5,4], [12,11,12], {s: face(8,10,8,6) for s in SIDES})]
    for d in range(4):
        for label, x, y, w, h in tabs:
            body.append(tab(label,d,x,y,w,h))
    model(BLOCK/(name+".json"), {"parent": "minecraft:block/block",
          "textures": {"case": texture, "particle": texture}, "elements": body})
    return {f"axis={axis},connection={connection}": dict(model=texture, **angles)
            for axis,angles in AXES.items()}


if __name__ == "__main__":
    states = build("unpaired", [("Jaw",0,6,2,4), ("Jaw",6,6,2,4)])
    states.update(build("forward", [("Straight link",0,6,8,4)]))
    states.update(build("reverse", [("Return",0,8,4,2), ("Return",4,6,4,2)]))
    model(ASSET/"blockstates"/(BASE+".json"), {"variants": states})
