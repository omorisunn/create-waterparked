"""Item costs for the specific survival schematics shipped with the project.

These rules are checked against live Create 6.0.10 checklists. Check the cannon
when introducing a new multiblock or a block with custom item requirements.
"""

from collections import Counter

PARTS = {
    1: "copper_pipe", 3: "brass_pump", 5: "fluid_port",
    12: "return_drain", 24: "diving_platform",
}
SUBSTITUTE = {
    "minecraft:redstone_wire": "minecraft:redstone",
    "create:andesite_encased_shaft": "create:shaft",
}
# Non-standard max stack sizes for the measured materials, keyed by registry ID.
LIMITS = {}


def cost(state, block):
    name = state["Name"]
    props = state.get("Properties", {})
    if name in {"minecraft:air", "minecraft:water"}:
        return ()
    if name.startswith("create_waterparked:") and name.endswith("_changing_curtain"):
        if props["half"] == "upper":
            return ()
    if name == "create_waterparked:brass_springboard" and props["part"] == "head":
        return ()
    if name == "create_waterparked:brass_swim_hoop" and props["piece"] != "base":
        return ()
    if name == "create_waterparked:micro_waterpark":
        data = block["nbt"]
        if data["Occupied"].bit_count() != len(data["Parts"]) or any(data["Water"]):
            raise ValueError("Invalid micro grid or unexpected stored water")
        parts = []
        for word in data["Parts"]:
            part = word & 255
            if part not in PARTS:
                raise ValueError(f"Check new or unsupported micro part {part} against the cannon")
            parts.append("create_waterparked:micro_" + PARTS[part])
        return parts
    return (SUBSTITUTE.get(name, name),)


def bill(root):
    """A micro grid takes a single shot but charges for all the parts inside it."""
    items, shots = Counter(), 0
    for block in root["blocks"]:
        state = root["palette"][block["state"]]
        required = cost(state, block)
        if required:
            items.update(required)
            shots += 1
    return dict(sorted(items.items(), key=lambda row: (-row[1], row[0]))), shots
