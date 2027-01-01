"""Check 16 px icon frames in source assets or a built mod.

Run python3 assetgen/models/check_item_icons.py [path/to/mod.jar].
"""
import argparse
import json
import struct
import zipfile
from pathlib import Path

MOD = "create_waterparked"
ROOT = f"assets/{MOD}/"
SOURCE = Path(__file__).resolve().parents[2] / "src/main/resources"


def frame_size(png, metadata):
    if png[:8] != b"\x89PNG\r\n\x1a\n" or png[12:16] != b"IHDR":
        raise ValueError("not a PNG")
    w, h = struct.unpack(">II", png[16:24])
    animation = metadata.get("animation")
    if animation is None:
        return w, h
    if "width" in animation or "height" in animation:
        fw, fh = animation.get("width", w), animation.get("height", h)
    else:
        fw = fh = min(w, h)
    if min(fw, fh) <= 0 or w % fw or h % fh:
        raise ValueError(f"invalid {fw}x{fh} frame in {w}x{h} animation")
    return fw, fh


def check(paths, read):
    models = {path[7:-5]: json.loads(read(path)) for path in paths
              if path.startswith("models/item/") and path.endswith(".json")}
    if not models:
        raise SystemExit("No item models found")

    icons, parts, atlases = set(), set(), set()
    flat = 0
    for name, model in models.items():
        # Overrides (including the edited sketch) are separate item models. Follow local
        # parents as well, so a child that changes a texture alias gets checked.
        textures, visited = {}, set()
        current = name
        while current in models:
            if current in visited:
                raise ValueError(f"{name}: circular model parent {current}")
            visited.add(current)
            parent = models[current]
            textures = parent.get("textures", {}) | textures
            current = parent.get("parent", "").removeprefix(MOD + ":")
        layers = [key for key in textures if key.startswith("layer") and key[5:].isdigit()]
        if layers:
            flat += 1
        if current in ("minecraft:item/generated", "minecraft:item/handheld") and "layer0" not in layers:
            raise ValueError(f"{name}: missing layer0")
        for layer in layers:
            texture, aliases = textures[layer], set()
            while texture.startswith("#"):
                if texture in aliases:
                    raise ValueError(f"{name}: circular texture alias {texture}")
                aliases.add(texture)
                texture = textures[texture[1:]]
            if texture.startswith(MOD + ":"):
                icons.add(texture.split(":", 1)[1])
        parts.update(t.split(":", 1)[1] for t in textures.values() if t.startswith(MOD + ":item/"))
        # The drink's primary 64x64 UV sheet wraps a 3-D mesh. Only exempt the declared
        # main sheet, never a flat layer, separate needle, or other state sprite.
        if model.get("elements") and model.get("texture_size") and textures.get("0") == f"{MOD}:{name}":
            atlases.add(name)

    sprites = {p[9:-4] for p in paths if p.startswith("textures/") and p.endswith(".png")}
    # Keep spare attachment sprites and the depth gauge states at native icon size too.
    icons.update(t for t in sprites | parts if t.startswith("item/") and t not in atlases)
    tools = {s for s in sprites if s.startswith(("gui/pliers/", "gui/door_mode_")) or
             (s.startswith("gui/sketch/") and s.split("/")[-1] not in ("hover", "knob", "slot", "track"))}
    problems = []
    for texture in sorted(icons | tools):
        png = f"textures/{texture}.png"
        if png not in paths:
            problems.append(f"{texture}: missing texture")
            continue
        meta = png + ".mcmeta"
        w, h = frame_size(read(png), json.loads(read(meta)) if meta in paths else {})
        if (w, h) != (16, 16):
            problems.append(f"{texture}: {w}x{h}, expected 16x16")
    if problems:
        raise SystemExit("\n".join(problems))
    print(f"PASS: {len(models)} item models, {flat} flat models, {len(icons)} item sprites "
          f"and {len(tools)} tool icons checked at 16x16")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path, nargs="?")
    args = parser.parse_args()
    if args.jar:
        with zipfile.ZipFile(args.jar) as jar:
            check({p[len(ROOT):] for p in jar.namelist() if p.startswith(ROOT)}, lambda p: jar.read(ROOT + p))
    else:
        root = SOURCE / ROOT
        check({p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file()}, lambda p: (root / p).read_bytes())
