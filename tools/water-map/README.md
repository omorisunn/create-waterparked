# 分层注水图生成器 · Offline water map

在仓库根目录运行以下命令，需 Python 3.10 或以上版本。无需安装依赖。
Run from the repository root with Python 3.10 or newer. The generator uses only the standard library.

```sh
python3 -B tools/water-map/generate.py
python3 -B tools/water-map/generate.py --check
python3 -B tools/water-map/test_map.py
```

生成器读取 `examples/*/*.nbt`、同目录下说明的中英标题和模组语言文件。请修改此目录下的模板、样式和脚本，再重新生成 `examples/water-map.html` 和 `guide/survival-schematics.md` 内带标记的表格。HTML 可单独离线使用。要保留说明和下载链接，需保留随蓝图包提供的目录结构。

The generator reads the example NBT files, bilingual README titles and mod language files. Edit the template, styles and JavaScript here. Only the marked table in the guide is regenerated. The map works as a standalone file. Keep the guide folder layout for local links and schematic downloads.

## Adding an example

- Follow the existing paths and title format. Use the registered item ID as the inventory key. Add external names and any manual priming points in `generate.py`. The grid includes sources and waterlogged cells separately. Automatic fixture frames reserve space without charging an item.
- Check new materials against the Survival Schematicannon checklist, including halves, placed structures, encasing substitutions and micro parts. Extend `materials.py` if necessary. `PARTS` follows the low byte in `MicroPartDef`. New micro IDs must be reviewed before generating a bill. If an item has a non-default stack limit, record its registered limit in `LIMITS`.
- Verify placement, water and pressure in the specific attraction’s GameTest. Check both languages, the print preview with and without X/Z labels, barrel counts and material rows. Labelled pages use a 10 mm pitch on A4 landscape at 100% scale.
- Regenerate and commit both outputs. Run `parkSchematicPack` to build the player archive. No Python or network connection is needed to use the map.
