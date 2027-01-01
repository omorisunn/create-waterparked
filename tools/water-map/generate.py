#!/usr/bin/env python3
"""Build the offline water map directly from the example schematics and block names."""

import argparse
import gzip
from itertools import groupby
import json
from pathlib import Path
import re
from runpy import run_path
import sys

from materials import LIMITS, bill

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUTPUT = ROOT / "examples/water-map.html"
GUIDE = ROOT / "guide/survival-schematics.md"
LANG = ROOT / "src/main/resources/assets/create_waterparked/lang"
# The same bounded NBT reader as the offline shaft diagnostic. No pip dependencies.
nbt = run_path(str(ROOT / "guide/roller_links.py"))["nbt"]
EXTERNAL = {
    "create:analog_lever": "模拟拉杆", "create:andesite_casing": "安山机壳",
    "create:andesite_encased_shaft": "安山传动杆箱", "create:cogwheel": "齿轮",
    "create:fluid_pipe": "流体管道", "create:fluid_tank": "流体储罐",
    "create:gearbox": "十字齿轮箱", "create:hand_crank": "手摇曲柄",
    "create:item_drain": "分液池", "create:large_cogwheel": "大齿轮", "create:pulse_extender": "脉冲延长器",
    "create:mechanical_pump": "动力泵", "create:shaft": "传动杆", "create:water_wheel": "水车",
    "minecraft:air": "空气", "minecraft:barrel": "木桶", "minecraft:chiseled_sandstone": "錾制砂岩",
    "minecraft:comparator": "红石比较器", "minecraft:cornflower": "矢车菊",
    "minecraft:cyan_wool": "青色羊毛", "minecraft:fern": "蕨", "minecraft:flowering_azalea_leaves": "盛开的杜鹃树叶",
    "minecraft:glass": "玻璃", "minecraft:gold_block": "金块", "minecraft:hopper": "漏斗",
    "minecraft:jungle_leaves": "丛林树叶", "minecraft:jungle_log": "丛林原木", "minecraft:lantern": "灯笼",
    "minecraft:lever": "拉杆", "minecraft:note_block": "音符盒", "minecraft:orange_tulip": "橙色郁金香",
    "minecraft:oxeye_daisy": "滨菊", "minecraft:pink_tulip": "粉红色郁金香", "minecraft:red_tulip": "红色郁金香",
    "minecraft:redstone_lamp": "红石灯",
    "minecraft:redstone_block": "红石块", "minecraft:redstone_wire": "红石线", "minecraft:repeater": "红石中继器",
    "minecraft:rooted_dirt": "缠根泥土", "minecraft:smooth_sandstone": "平滑砂岩",
    "minecraft:soul_sand": "灵魂沙", "minecraft:spruce_planks": "云杉木板", "minecraft:spruce_slab": "云杉木台阶",
    "minecraft:spruce_trapdoor": "云杉木活板门", "minecraft:redstone": "红石粉",
    "minecraft:spruce_stairs": "云杉木楼梯", "minecraft:stone": "石头", "minecraft:stone_button": "石头按钮",
    "minecraft:stripped_jungle_log": "去皮丛林原木", "minecraft:stripped_spruce_log": "去皮云杉原木",
    "minecraft:water": "水", "minecraft:white_wool": "白色羊毛",
}
ENGLISH = {
    "minecraft:redstone": "Redstone Dust", "minecraft:comparator": "Redstone Comparator", "minecraft:repeater": "Redstone Repeater",
}
# Manual commissioning is distinct from filling a world cell. Coordinates are local.
SERVICE = {
    "dive_loop": {(2, 2, 7): ("create_waterparked:micro_waterpark", "balloon")},
    "slide_return": {(3, 3, 3): ("create_waterparked:waterslide_anchor", "anchor")},
}


def names(block_id, langs, item=False):
    if block_id in EXTERNAL:
        english = ENGLISH.get(block_id, block_id.split(":")[1].replace("_", " ").title())
        return EXTERNAL[block_id], english
    suffix = block_id.replace(":", ".")
    key = "item." + suffix if item and "item." + suffix in langs[0] else "block." + suffix
    try:
        return tuple(lang[key] for lang in langs)
    except KeyError as error:
        raise ValueError("Missing block name " + block_id) from error


def classify(state, service):
    name = state["Name"]
    props = state.get("Properties", {})
    if service is not None:
        if name != service[0]:
            raise ValueError("Schematic no longer matches a manual priming point")
        return service[1]
    if name == "minecraft:water":
        if props.get("level", "0") != "0":
            raise ValueError("Flowing water requires a separate map symbol")
        return "source"
    if props.get("waterlogged") == "true":
        return "logged"
    if name == "create_waterparked:brass_rinse_shower":
        return "rinse"
    if name == "minecraft:air":
        return "air"
    return "block"


def plan(path, palette):
    with gzip.open(path, "rb") as stream:
        root = nbt(stream.read(32 * 1024 * 1024))
    ident = path.stem
    site = path.parent.name
    if not re.fullmatch(r"[a-z0-9_]+", ident) or not re.fullmatch(r"[a-z0-9-]+", site):
        raise ValueError("Unsupported example name " + str(path))
    title = (path.parent / "README.md").read_text(encoding="utf-8").splitlines()[0]
    left, right = title.removeprefix("# ").strip().split(" · ")
    titles = [left, right] if re.search(r"[\u4e00-\u9fff]", left) else [right, left]
    width, height, depth = root["size"]
    if min(root["size"]) < 1 or width * height * depth > 1_000_000:
        raise ValueError("Unexpected schematic volume")
    layers = [[0] * (width * depth) for _ in range(height)]
    occupied = set()
    frames = set()
    remaining = SERVICE.get(ident, {}).copy()
    for block in root["blocks"]:
        x, y, z = pos = tuple(block["pos"])
        if pos in occupied or any(not 0 <= n < m for n, m in zip(pos, root["size"])):
            raise ValueError(f"{ident} invalid position {pos}")
        occupied.add(pos)
        state = root["palette"][block["state"]]
        name = state["Name"]
        kind = classify(state, remaining.pop(pos, None))
        if name == "create_waterparked:whirlpool_jet_jumbo":
            # The eight empty positions become non-billable frame blocks on placement.
            frames.update((x + dx, y, z + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)
                          if dx or dz)
        if name == "create:item_drain":
            kind = "gate" if ident == "splashgate" else "drain"
        layers[y][z * width + x] = palette.setdefault((name, kind), len(palette))
    for x, y, z in sorted(frames):
        if not (0 <= x < width and 0 <= z < depth) or (x, y, z) in occupied:
            raise ValueError(f"{ident} obstructed or unsupported fixture footprint")
        key = ("create_waterparked:fixture_frame", "block")
        layers[y][z * width + x] = palette.setdefault(key, len(palette))
    if remaining:
        raise ValueError(f"{ident} missing priming point")

    def encode(layer):
        # Row-major, north to south. Every pair is [run length, global palette index].
        return [n for index, cells in groupby(layer) for n in (sum(1 for _ in cells), index)]

    stock, shots = bill(root)
    return dict(id=ident, site=site, name=titles, size=root["size"], layers=list(map(encode, layers)),
                stock=stock, shots=shots)


def collect():
    langs = [json.loads((LANG / (code + ".json")).read_text(encoding="utf-8"))
             for code in ["zh_cn", "en_us"]]
    palette = {("minecraft:air", "air"): 0}
    plans = [plan(path, palette) for path in sorted((ROOT / "examples").glob("*/*.nbt"))]
    if len({p["id"] for p in plans}) != len(plans):
        raise ValueError("Schematic names must be unique")
    cells = [dict(id=block, kind=kind, name=names(block, langs)) for block, kind in palette]
    used = sorted({key for entry in plans for key in entry["stock"]})
    items = {key: dict(name=names(key, langs, item=True), limit=LIMITS.get(key, 64)) for key in used}
    return dict(cells=cells, plans=plans, items=items)


def guide(data):
    """Refresh only the summary table in the hand-written bilingual guide."""
    before, table = GUIDE.read_text(encoding="utf-8").split("<!-- WATER_MAP_BEGIN -->")
    _, after = table.split("<!-- WATER_MAP_END -->")
    rows = [
        "<!-- WATER_MAP_BEGIN -->",
        "| 设施 · Site | 分层图 · Map | X × Y × Z | 建材 · Items | 计划发射 · Shots | 火药 · Powder | 水源 · Sources | 含水 · Logged |",
        "|---|---|---|---:|---:|---:|---:|---:|",
    ]
    for entry in sorted(data["plans"], key=lambda p: sum(p["stock"].values())):
        ident, site = entry["id"], entry["site"]
        items, shots = sum(entry["stock"].values()), entry["shots"]
        title = " · ".join(entry["name"])
        size = " × ".join(map(str, entry["size"]))
        counts = {"source": 0, "logged": 0}
        for runs in entry["layers"]:
            for length, index in zip(runs[::2], runs[1::2]):
                kind = data["cells"][index]["kind"]
                if kind in counts:
                    counts[kind] += length
        rows.append(f"| [{title}](../examples/{site}/README.md) | [`{ident}`](../examples/water-map.html#{ident}) "
                    f"| {size} | {items:,} | {shots:,} | {(shots + 399) // 400} "
                    f"| {counts['source']} | {counts['logged']} |")
    return before + "\n".join(rows) + "\n<!-- WATER_MAP_END -->" + after


def build(data):
    payload = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
    payload = payload.replace("&", r"\u0026").replace("<", r"\u003c").replace(">", r"\u003e")
    def read(name):
        return (HERE / name).read_text(encoding="utf-8")

    return (read("template.html").replace("/*STYLE*/", read("map.css"))
            .replace("/*PROGRAM*/", read("map.js")).replace("/*DATA*/", payload))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Fail if the checked-in file needs rebuilding")
    args = parser.parse_args()
    data = collect()
    for out, contents in [(OUTPUT, build(data)), (GUIDE, guide(data))]:
        encoded = contents.encode("utf-8")
        if args.check:
            if not out.is_file() or out.read_bytes() != encoded:
                sys.exit(f"Run python3 tools/water-map/generate.py to refresh {out.relative_to(ROOT)}")
        else:
            out.write_bytes(encoded)
        print(f"{out.relative_to(ROOT)} ({len(encoded):,} bytes)")
