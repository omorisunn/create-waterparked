# 旧存档里的关联滚道

请先关闭世界，备份整个存档，在副本中检查。升级到 `1.0.1-beta.pool.4` 后，先让原设备及其相邻区块进入模拟距离。**单处设备和相邻滚道通常只需要加载原址。** 无需前往世界原点。

旧版如果在同一游戏刻装配多段滚道并保存，可能把相距很远的滚道记为一组。用 Sable 2.0.3 和 `pool.3` 存档测试时，两段相隔 1,024 格的滚道只加载一处时都在等待。两处同时加载后，两段滚道和各自的上下层货物都回来了。

## 核对日志

1. 在服务器或单人游戏的 `logs/latest.log` 搜索 `Recovering zeroed out bounds`。即使标成 `ERROR`，这行也只表示 Sable 尝试按保存的位置重建全零范围。它不能证明滚道已经出现。
2. 找到 `pose` 中 `position` 靠近原设备的记录。用它的 `uuid` 和 `relations` 核对另一条记录。两条记录应互列对方的编号，位置应分别靠近同一维度的两处已知设备。`relations=[]` 表示该条记录没有加载依赖。
3. `position` 是装置的位置，可能偏离传动杆。`rotationPoint` 是内部坐标，`in chunk` 是存储索引。请用原传动杆的实际方块坐标。若两条记录共用一个索引，在另一处可能看不到日志。没有日志时请保留备份，避免猜测。

## 可选的只读检查

如果日志不全，可以下载 [roller_links.py](roller_links.py)。它只读取已关闭的存档副本，无需联网或安装第三方包。使用 Python 3.8 或更新版本，在脚本目录运行下列命令。替换目录和 X Y Z。目录中应同时有 `region` 和 `sublevels`，坐标必须指向仍在原处的传动杆。

```sh
python3 -I -B roller_links.py "维度副本目录" X Y Z
```

脚本会核对传动杆的编号、原位置和关联记录。如果显示“等待复位的原位置”，那里可能只有障碍物。请检查滚道原址及上方的回收空间。若显示“无法确认”，请保留坐标和日志，勿覆盖原设备。

## 一起加载已确认的两处设备

暂停供货。让玩家分别留在两处原址，让两段滚道及相邻区块同时处于模拟距离内。等两段都出现后，核对各自的上、下两条货道和角度。再保持加载数秒，保存并退出。重开世界，在两处原址分别检查。

## 单人管理员的临时办法

两根相距较远的原传动杆都还在，且无法让玩家同时守在两处时，可用此法。请在备份副本中操作，先核实两根传动杆的编号及关联关系。脚本可以离线核对两处。管理员也可以在游戏内对已加载的传动杆执行 `/data get block X Y Z RunId` 核对编号。

留在一处，让这里的整段滚道保持在模拟距离内。以下命令中的 X Z 都是**同一维度另一根原传动杆的实际方块坐标**。保留负号，省略高度。切勿直接代入日志中的坐标或区块编号。

1. 执行 `/forceload query X Z`。若原来就已强制加载，请保留设置，跳过添加和撤销操作。若权限不足或结果不明确，到此为止。
2. 仅当查询明确显示尚未强制加载时，执行一次 `/forceload add X Z`。若添加失败，请停在这一步，不要撤销任何条目。滚道出现后，核对货物，让世界再运行至少 200 游戏刻（正常速度约十秒）。若服务器卡顿，请多等一会儿。撤销前再次核对远端传动杆的 `RunId`。添加成功并不代表传动杆已经开始运转。
3. **仅当自己本次添加成功时**，无论是否恢复，都应撤销该条目。在原维度执行 `/forceload remove X Z`，再用原查询命令核对。保存并重开世界，分别到两处检查。若仍未恢复，保留日志和原备份，不要盲目扩大加载范围。

# Linked roller decks in older saves

Close the world, back up the whole save and test a copy. After upgrading to `1.0.1-beta.pool.4`, keep the equipment and nearby chunks inside simulation distance. **Single sites and neighboring decks usually need only local activity.** You can leave the world origin unloaded.

An older build could link distant decks if the world was saved in the same tick they were assembled. In a `pool.3` save tested with Sable 2.0.3, both decks stayed on hold while only one of two sites 1,024 blocks apart was active. Both decks and both lanes of each returned when the two sites were active together.

## Check the log

1. Search the server or single-player `logs/latest.log` for `Recovering zeroed out bounds`. Even at `ERROR` level this line only means Sable attempted to rebuild zeroed bounds around a saved position. Confirm the deck in the world.
2. Find a record whose `pose` contains a `position` near the equipment. Compare its `uuid` and `relations` with the other record. Each should list the other's ID, and their positions should match two known sites in the same dimension. An empty `relations=[]` means this record has no loading dependencies.
3. The body’s `position` may differ from the shaft. The `rotationPoint` uses internal coordinates and `in chunk` names a storage index. Use the actual block coordinates of the original shaft. If both records share an index, visiting the other site alone may produce no log entry. Keep the backup and avoid guessing.

## Optional read-only check

If the log is incomplete, download [roller_links.py](roller_links.py). It reads a closed copy of the save offline using Python 3.8 or later and its standard library. Run the command from the script folder. Replace the path and X Y Z. The folder must contain both `region` and `sublevels`. Use the coordinates of a world shaft still in place.

```sh
python3 -I -B roller_links.py "path to dimension copy" X Y Z --en
```

The script checks shaft IDs, original positions and links. A pending return can have an obstruction at its old shaft. Check the space along the row and above it for safe recovery. If the result is inconclusive, keep the coordinates and logs and leave the equipment intact.

## Load both confirmed sites together

Pause incoming cargo. Have players stay near each site so both decks and neighboring chunks remain within simulation distance together. Once both appear, check each deck’s two lanes and angle. Keep both sites active for a few more seconds, save and exit. Reopen the world and check both locations.

## Temporary option for a solo operator

Use this only if both distant shafts still exist and players cannot stay at both sites. Work on a backup copy. Confirm the mutual link and both shaft IDs first. The script can check both shafts offline. In game, an operator can check a loaded shaft with `/data get block X Y Z RunId`.

Stay at one site with the entire deck inside simulation distance. For the commands below, use **the other shaft’s actual block coordinates X Z in the same dimension**. Keep any minus signs and omit the height. Avoid using coordinates or chunk numbers copied from the log.

1. Run `/forceload query X Z`. If the chunk is already forced, preserve it and skip both add and remove. Stop if permissions or the result are unclear.
2. Only if the chunk is unforced, run `/forceload add X Z` once. If that fails, stop without removing anything. After the deck appears, check its cargo and wait at least 200 game ticks (ten seconds at normal speed). Allow longer if the server is lagging. Check the remote shaft’s `RunId` again before cleanup. A successful add alone does not mean the shaft has started ticking.
3. **Only if your add command succeeded**, remove that entry even if recovery fails. Run `/forceload remove X Z` in the original dimension, then repeat the query. Save, reopen and check each site. If recovery still fails, keep the logs and original backup and avoid forcing more chunks.
