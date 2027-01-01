"""Read-only mass balance for an unedited Copper Tideworks save, before or after a ride."""

import argparse
import json
from collections import Counter
from pathlib import Path

from lighting.chunks import Region

SHEETS = {
    "minecraft:copper_ingot": "create:copper_sheet",
    "minecraft:iron_ingot": "create:iron_sheet",
    "minecraft:gold_ingot": "create:golden_sheet",
}
CAPACITY = 27 * 64
MACHINES = dict(
    timer="create:pulse_timer",
    stock="minecraft:barrel",
    hopper="minecraft:hopper",
    dropper="minecraft:dropper",
    roller="create_waterparked:roller_conveyor",
    depot="create:depot",
    press="create:mechanical_press",
    chute="create:smart_chute",
    bin="minecraft:barrel",
)


def positions(deck):
    x, y, z = deck["start"]
    end = deck["end"]
    length = deck["length"]
    dx, dz = (end[0] - x) // (length - 1), (end[2] - z) // (length - 1)
    if abs(dx) + abs(dz) != 1 or tuple(end) != (x + dx * (length - 1), y, z + dz * (length - 1)):
        raise ValueError(f"Invalid roller run at {x, y, z}")

    def at(i, dy=0):
        return x + i * dx, y + dy, z + i * dz

    return dict(
        timer=at(-2),
        stock=at(-1, 2),
        hopper=at(-1, 1),
        dropper=at(-1),
        roller=at(0),
        depot=at(length),
        press=at(length, 2),
        chute=at(length, -1),
        bin=at(length, -2),
    )


def inspect_lines(decks, tiles):
    counts = Counter(supply=0, rolling=0, pressing=0, chute=0, delivered=0)
    products, errors = Counter(), []
    for row in decks:
        raw = row["item"]
        sheet = SHEETS[raw]
        route = positions(row)
        held = {part: tiles.get(p, {}) for part, p in route.items()}
        for part, state in held.items():
            if state.get("id") != MACHINES[part]:
                errors.append(("machine", route[part], MACHINES[part], state.get("id")))
        if held["chute"].get("Filter", {}).get("id") != sheet:
            errors.append(("filter", route["chute"], sheet))
        # Filter examples and client-only shadows carry no material. Count a
        # transported stack once in its controller, not again in each segment.
        in_depot = held["depot"]
        bins = {
            "supply": [
                item for part in ("stock", "hopper", "dropper") for item in held[part].get("Items", ())
            ],
            "rolling": [v["Item"] for v in held["roller"].get("Inventory", {}).get("Items", ())],
            "pressing": [
                in_depot.get("HeldItem", {}).get("Item", {}),
                *[v["Item"] for v in in_depot.get("Incoming", ())],
                *in_depot.get("OutputBuffer", {}).get("Items", ()),
            ],
            "chute": [held["chute"].get("Item", {})],
            "delivered": held["bin"].get("Items", ()),
        }
        total = 0
        for part, stacks in bins.items():
            for stack in stacks:
                if not stack:
                    continue
                item, n = str(stack["id"]), int(stack.get("count", 1))
                expected = (sheet,) if part in ("chute", "delivered") else (raw,)
                if item not in expected and not (part == "pressing" and item == sheet):
                    errors.append(("misrouted", route["roller"], part, item))
                if part == "delivered":
                    products[item] += n
                counts[part] += n
                total += n
        if total != CAPACITY:
            errors.append(("balance", route["roller"], total, CAPACITY))
    if not decks:
        errors.append(("no rollers",))
    return dict(lines=len(decks), counts=counts, total=sum(counts.values()), products=products, errors=errors)


def audit(world):
    score = json.loads((world / "tidal-show.json").read_bytes())
    decks = [r for r in score["stations"] if r["kind"] == "deck"]
    keys = {p for row in decks for p in positions(row).values()}
    tiles, regions = {}, {}
    for x, z in {(x >> 4, z >> 4) for x, _, z in keys}:
        path = world / "region" / f"r.{x >> 5}.{z >> 5}.mca"
        if path not in regions:
            regions[path] = Region(path)
        data = regions[path].chunk((x & 31) + (z & 31) * 32)
        for be in data.get("block_entities", ()):
            p = tuple(int(be[k]) for k in "xyz")
            if p in keys:
                tiles[p] = be
    return inspect_lines(decks, tiles)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument(
        "--require-output", action="store_true", help="Require all three sheet types after a ride"
    )
    args = parser.parse_args()
    result = audit(args.world)
    if args.require_output:
        for item in SHEETS.values():
            if not result["products"][item]:
                result["errors"].append(("no output", item))
    print(json.dumps(result, indent=2))
    raise SystemExit(1 if result["errors"] else 0)
