"""Build the self-contained visitor guide from the public map and local stills."""

import base64
import html
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent
GUIDE = ROOT / "handbook"
DEPENDENCIES = json.loads((GUIDE / "dependencies.json").read_bytes())
PARK_VERSION = "1.1.0-beta"
TITLE = DEPENDENCIES["name"]
# Windows reserves the ASCII colon in file names. The manifest and world title keep it.
STEM = TITLE.replace(":", "：")
SAVE_FOLDER = TITLE.replace(":", "")
LABELS = [
    ("Create", "6.0.10"),
    ("Kotlin for Forge", "5.14.0"),
    ("Sable", "2.0.3"),
    ("Simulated Coasters", "0.1.5"),
    ("Sodium", "0.8.12"),
    ("Create Aeronautics", "1.3.3"),
    ("Create Deco", "2.1.3"),
    ("ReForgedPlay", "0.3"),
    ("Sable ReForgedPlay Compat", "1.0.0"),
]
# The two ends of the ride share one physical garden. The optional route
# index follows the portal pairs. There is no player or camera timeline.
CHAPTERS = [
    ("home", "后院", "记住木台下那截短短的红滑梯。"),
    ("grotto", "繁茂洞穴", "出了晶洞，脚下就是峡谷。"),
    ("liminal", "黄色回廊", "穿过层层相似的走廊，听听白瓷大厅里的水声。"),
    ("resort", "乐园正门", "放慢速度滑过打开的机械门，抬头看穹顶。"),
    ("factory", "铜管工厂", "顺着滚筒上的金属锭，找找正在工作的动力冲压机。"),
    ("coastline", "海岸列车", "透过滑槽看列车转过弯道，再飞上车顶，从车头跃出。"),
    ("coast", "滑梯街", "越过店铺的屋檐，看看哪条滑梯的波峰最高。"),
    ("reef", "水下赛道", "潜入泳池，和隔壁泳道的选手比一程。"),
    ("falls", "激流飞舟", "穿过瀑布时抬头，留意从上方掠过的船。"),
    ("ocean", "海底廊道", "隔着玻璃，看看海豚能陪你游多远。"),
    ("skyport", "云港飞艇", "越过旋转桥和升降桥，绕着甲板滑两圈，跟随飞艇转向对岸。"),
    ("returnway", "高空回程", "连过两处断口，跟着滑梯钻入地下。"),
    ("home", "回到后院", "浮出水面，回头找找出发时的木台。"),
]


def picture(p):
    return "data:image/png;base64," + base64.b64encode(p.read_bytes()).decode("ascii")


def route(score):
    if score.get("format") != 3 or score.get("edition") != "public":
        raise ValueError("The guide needs the matching public map")
    stages = [key for key, _, _ in CHAPTERS]
    pairs = [(link["fromStage"], link["toStage"]) for link in score["links"]]
    expected = list(zip(stages, stages[1:])) + [("liminal", "liminal")] * 4 + [("skyport", "skyport")]
    rooms = [r["name"] for r in score["rooms"]]
    if sorted(rooms) != sorted(set(stages)) or pairs != expected:
        raise ValueError("The guide and map have different portal connections")
    return "".join(
        f'<li><span>{i:02d}</span><div><b>{html.escape(title)}</b>{html.escape(note)}</div></li>'
        for i, (_, title, note) in enumerate(CHAPTERS, 1)
    )


def page(score):
    mods = []
    downloads = zip(LABELS, DEPENDENCIES["files"], strict=True)
    for (title, version), ref in sorted(downloads, key=lambda pair: pair[0][0] == "Sodium"):
        link = html.escape(ref["downloads"][0], quote=True)
        status = "拍摄" if "ReForgedPlay" in title else ("推荐" if title == "Sodium" else "必需")
        mods.append(
            f'<li><a href="{link}"><b>{html.escape(title)}</b><span>{html.escape(version)}</span>'
            f"<small>{status}</small><i aria-hidden=\"true\">↓</i></a></li>"
        )
    values = {
        "VERSION": html.escape(DEPENDENCIES["versionId"]),
        "PARK": PARK_VERSION,
        "TITLE": html.escape(TITLE),
        "STEM": html.escape(STEM),
        "SAVE": html.escape(SAVE_FOLDER),
        "GAME": html.escape(DEPENDENCIES["dependencies"]["minecraft"]),
        "LOADER": html.escape(DEPENDENCIES["dependencies"]["neoforge"]),
        "MODS": "".join(mods),
        "CHAPTERS": route(score),
        "ICON": picture(ROOT / "seed/icon.png"),
    }
    for key in ["hero", "living", "stairs", "entry", "end"]:
        values[key] = picture(GUIDE / "stills" / (key + ".png"))
    body = (GUIDE / "guide.html").read_text(encoding="utf-8")
    for key, value in values.items():
        body = body.replace("[[" + key + "]]", value)
    if "[[" in body:
        raise ValueError("Unresolved guide placeholder")
    return body.encode("utf-8")
