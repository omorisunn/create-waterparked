"use strict";

const $ = id => document.getElementById(id);
const {plans, cells, items} = JSON.parse($("data").textContent);
const copy = {
  title: ["分层注水图", "Water filling plans"],
  print: ["打印", "Print"],
  plan: ["选择蓝图", "Schematic"],
  layer: ["高度 Y", "Layer Y"],
  marked: ["有注水点", "Water or inlet"],
  legend: ["图例", "Key"],
  units: ["本层 / 全图", "Layer / total"],
  settings: ["显示与打印", "View & print"],
  labels: ["标注注水格的 X 和 Z", "Label water cells with X and Z"],
  all: ["打印全部注水层", "Print all layers with water or inlets"],
  smaller: ["缩小", "Zoom out"], larger: ["放大", "Zoom in"], fit: ["适应窗口", "Fit"],
  next: ["下一格 →", "Next cell →"],
  origin: ["按蓝图默认朝向，左上角朝西北。以西北底角为原点 (0, 0, 0)。",
           "Default orientation. The bottom northwest corner (0, 0, 0) is at the top left."],
  how: ["点选格子或按方向键查看方块。图中上北下南，向右为东，每格对应一个方块。",
        "Select a cell or use the arrow keys. North is up, east is right. One square per block."],
  siteGuide: ["搭建说明", "Build notes"], guide: ["生存施工指南", "Survival guide"],
  source: ["水源", "Water source"], logged: ["含水方块", "Waterlogged"], service: ["设备注水口", "Inlet"],
  block: ["建筑方块", "Structure"], air: ["留空", "Air"],
  noWater: ["本图无需补水。点选方块可核对施工位置。", "No filling needed. Select blocks to check the build."],
  dryLayer: ["本层无需注水。带圆点的高度有水源或设备注水口。", "This layer is dry. A dot marks each layer with water or inlets."],
  sourceTip: ["先围好池壁。由下向上逐层补齐水源，等水面平稳后再检查缺口。", "Build the walls first. Fill sources from the bottom up, let the water settle and check for gaps."],
  loggedTip: ["保留方块，手持水桶注水。已含水的方块无需重复注水。", "Keep this block in place. Use a water bucket on it if it is still dry."],
  hoop: ["可潜行用扳手收起潜泳环，补齐水源后面朝东，装回信号灯上。", "Sneak and wrench off each hoop. Fill the pool, then face east and reinstall it on its signal lamp."],
  drain: ["手持水桶右击分液池。每处倒一桶，等泵把水抽走。", "Right-click each Item Drain with one water bucket. Allow time for the pump to empty it."],
  pumpSwitch: ["从西岸的箭头瓷砖拨动拉杆。中继器延时 2 秒，两台微型黄铜泵才会启动。", "Use this lever from the arrow tile on the west bank. The repeaters delay both Micro Brass Pumps by two seconds."],
  cannonWell: ["在北侧井室往 (3, 1, 5)、(4, 1, 4)、(5, 1, 5) 各倒一桶水。待六格都成为水源再摇曲柄。", "From the north steps fill (3, 1, 5), (4, 1, 4) and (5, 1, 5). Let all six sources form before cranking."],
  cannonBall: ["站在水下黄砖上，竖直向下抛出一颗弹跳沙滩球。等球浮稳再平射。", "Stand on the yellow tile and throw a Bouncing Beach Ball straight down. Let it float before firing."],
  cannonCrank: ["按住手摇曲柄，带动两台动力泵。右侧三盏灯亮起后松手。", "Hold Use on the crank to drive both pumps. Release when all three lamps on the right light up."],
  cannonFire: ["空手右击水炮。拉杆断电时平射，通电时高射。", "Right-click the cannon with a free hand. Switch the lever off to pass the ball or on to open the Drench Tank."],
  sweepSwitch: ["站在东侧黄色踏桩上拨动拉杆，可使扫水转臂反转。", "Stand on the east yellow stone and flip this lever to reverse the Sweeper Jet."],
  floatDrain: ["右击分液池，倒入一桶水。升降浮台放出的水会流回下方的微型黄铜泵。", "Right-click with one water bucket. The Hydraulic Float returns its water to the Micro Brass Pump below."],
  sweepDrain: ["右击分液池，倒入一桶水。扫水转臂可工作 5 秒。每次重玩都要补水。", "Right-click with one water bucket for five seconds of spray. Refill for each run."],
  landingIntake: ["先给南侧取水井补齐 2 × 2 水源。动力泵应朝北，正对流体储罐。", "Fill the 2 × 2 well before starting the wheel. The pump faces north towards the Fluid Tank."],
  landingWheel: ["先注满河道和取水井，再打开活板门向下方注水。水车应达到 8 RPM。", "Fill the river and well first. Open the trapdoor and fill the cell below it. Check the wheel runs at 8 RPM."],
  landingCurrent: ["在格栅前铺满水源。四台推流器均应以 16 RPM 运转。", "Fill the lane in front of the grille with water sources. Check all four jets run at 16 RPM."],
  landingDock: ["手持 1×2 充气艇右击黄铜放艇台，再双手留空右击放艇。", "Load a 1×2 Inflatable Boat into the Brass Raft Dock. Right-click again with both hands empty to launch."],
  landingBerth: ["站在泊艇喷口西侧的十字齿轮箱上。趁船停稳右击登船。", "Stand on the Gearbox west of the Mooring Jet. Right-click the boat while it is stopped."],
  landingPass: ["接通拉杆让船直接通过。断电后恢复停靠。", "Turn the lever on for uninterrupted laps. Switch it off for the next stop."],
  diveDrain: ["在北侧橙色踏板上，手持水桶右击分液池。疾游穿过黄铜潜泳环后，水泵才会启动。", "Stand on the orange pad to the north. Right-click the Item Drain with a water bucket. Swim through the hoop to start the pump."],
  diveLift: ["在喷口上方铺满四层水源。游到扇叶上方并松开潜行键，随气泡上浮。", "Fill four layers of water sources above the lift. Swim over the impeller and release sneak to surface."],
  divePulse: ["脉冲延长器应设为 5 秒。它会延长潜泳环发出的信号，给水泵留出送水时间。", "Set the Pulse Extender to 5 seconds. It keeps the pump running after the hoop signal ends."],
  poloDrain: ["手持水桶右击分液池。每桶水可让下方的水球门回球四次。", "Right-click the Item Drain with one water bucket for four returns from the goal below."],
  gate: ["先启动水车，将模拟拉杆调至 0。分五次倒入五桶水，每次等约五秒。", "Start the wheels and set the Analog Lever to 0. Add five buckets to this drain, waiting about five seconds between pours."],
  wheel: ["暂时移开水车上方的顶窗，补齐两格水源，再盖好顶窗。", "Lift the windows above the wheels, fill both sources and put the windows back."],
  coveWell: ["先给水池加水。填满北侧取水井的四格水源，再给水车供水。", "Fill the pool first. Restore all four sources in the north intake well, then start the wheels."],
  coveWheel: ["打开水车上方的两扇活板门，补齐水源后再关好。", "Open the two trapdoors above the wheels. Fill the sources and close both trapdoors."],
  frame: ["旋流器的支架会自动展开。此处无需另备材料。", "The jet frame unfolds automatically. This cell requires no extra material."],
  gateWheel: ["移开水车上方两层玻璃，补齐两格水源，再装回玻璃。", "Lift both layers of glass above the wheels, fill both sources and replace the glass."],
  balloon: ["站在紧靠池水的微型回水地漏上方，垂直朝下掷出一个飞溅水气球，再拉下拉杆。", "Stand over the Micro Return Drain by the pool. Throw one Splash Balloon straight down, then switch the lever on."],
  anchor: ["先用水滑梯轨道连接高、低锚点。启动回水泵，手持水桶右击高处的锚点。", "Link the upper anchor to the lower one with Water Slide Track. Start the return pump and add a bucket to the upper anchor."],
  rinse: ["手持水桶右击冲淋器。一桶水可冲淋四次。", "Right-click the shower with a water bucket. One bucket supplies four rinses."],
  printTip: ["A4 横向，按实际大小打印", "A4 landscape at actual size"],
  page: ["页", "pages"], one: ["页", "page"],
  north: ["北", "N"],
  bill: ["蓝图加农炮备料单", "Schematicannon checklist"],
  unitsReady: ["已备齐", "Ready"],
  remaining: ["只看缺料", "Hide packed items"],
  uncheck: ["取消本图勾选", "Clear this list"],
  paperBill: ["打印备料单", "Print checklist"],
  checkTip: ["勾选已备齐的种类。每项列出总数、整组和余数。勾选记录保留到关闭或刷新本页为止。另备水、蓝图和游玩装备。",
             "Check off stocked materials. Each row gives the count, full stacks and remainder. Ticks last until you close or reload this page. Bring water, the schematic and play equipment separately."],
  ready: ["建材已齐。请另带火药。", "All materials packed. Bring Gunpowder separately."],
  kinds: ["种", "types"], count: ["件", "items"], slots: ["格物品栏", "inventory slots"],
  shots: ["次发射", "shots"], powder: ["个火药", "Gunpowder"]
};
let lang = 0;
const t = key => copy[key][lang];
const pad = n => String(n).padStart(2, "0");
const kinds = ["source","logged","service","block","air"];
const group = kind => kinds.includes(kind) ? kind : "service";
const marked = cell => ["source","logged","service"].includes(group(cell.kind));

function decode(plan) {
  const total = Array(kinds.length).fill(0);
  const layers = plan.layers.map((runs, y) => {
    const grid = [], targets = [], counts = Array(kinds.length).fill(0);
    for (let i = 0; i < runs.length; i += 2) {
      const cell = cells[runs[i + 1]], count = runs[i];
      const category = kinds.indexOf(group(cell.kind));
      total[category] += count;
      counts[category] += count;
      for (let j = 0; j < count; j++) {
        if (marked(cell)) targets.push(grid.length);
        grid.push(cell);
      }
    }
    return {y, grid, targets, counts};
  });
  return {...plan, layers, total, wet: layers.filter(layer => layer.targets.length)};
}

let plan, layer, selected, zoom = 1;
const labeled = () => $("labels").checked;
const width = () => plan.size[0];
const depth = () => plan.size[2];
const xz = index => [index % width(), Math.floor(index / width())];
const indexAt = (x,z) => z * width() + x;
const region = () => ({x:0, z:0, w:width(), d:depth()});
const clamp = (n,a,b) => Math.min(b, Math.max(a,n));

const colors = {source:"#92d5f4", logged:"#52b8a4", service:"#f9bd73", block:"#b7c8c7", air:"#fffef9"};
const strokes = {source:"#11557e", logged:"#083f38", service:"#74370b", block:"#849998", air:"#9ab0b1"};
const symbols = {
  source:"M.36 .5a.14 .14 0 1 1 .28 0a.14 .14 0 1 1 -.28 0",
  logged:"M.14 .65l.51-.51M.35 .86l.51-.51",
  service:"M.5 .18v.64M.18 .5h.64"
};
function symbol(kind) {
  return symbols[kind] ? `<path d="${symbols[kind]}" fill="${kind === "source" ? strokes[kind] : "none"}" stroke="${strokes[kind]}" stroke-width=".08"/>` : "";
}
function legend(parent,counts) {
  parent.replaceChildren();
  kinds.forEach((kind,i) => {
    const row = document.createElement("div");
    row.className = "key";
    row.innerHTML = `<div><svg viewBox="0 0 1 1" aria-hidden="true"><rect x=".025" y=".025" width=".95" height=".95" fill="${colors[kind]}" stroke="${strokes[kind]}" stroke-width=".05"/>${symbol(kind)}</svg>${t(kind)}</div><b>${counts[i]} <small>/ ${plan.total[i]}</small></b>`;
    parent.append(row);
  });
}

// All map coordinates are in blocks. Never stretch a layer to fill its viewport.
// Printed plans use one common pitch, including the last, partial tile.
const margin = (pitch,print) => print && labeled() ? .72 : Math.max(1.2, (print ? 7.8 : 32) / pitch);
function draw(floor,box,pitch,print) {
  const {x,z,w,d} = box;
  const m = margin(pitch,print);
  const axis = Math.max(.32, m / 3.25);
  const interval = axis > .61 ? 5 : axis > .43 ? 2 : 1;
  const unit = print ? "mm" : "px";
  const sw = clamp((print ? .13 : .7) / pitch,.014,.075);
  const groups = {source:"", logged:"", service:"", block:"", air:""};
  let marks = "", grid = "", numbers = "";
  for (let row = z; row < z+d; row++) {
    for (let col = x; col < x+w; col++) {
      const cell = floor.grid[indexAt(col,row)], kind = group(cell.kind);
      groups[kind] += `M${col} ${row}h1v1h-1Z`;
      if (!marked(cell)) continue;
      if (labeled()) {
        const corner = kind === "logged" ? "M0 0v.28L.28 0Z" : kind === "service" ? "M0 0h1v.1H0Z" : "M.06 .06h.12v.12H.06Z";
        marks += `<g transform="translate(${col} ${row})" fill="#112f38"><path d="${corner}" fill="${strokes[kind]}"/><text x=".5" y=".46">X${pad(col)}</text><text x=".5" y=".8">Z${pad(row)}</text></g>`;
      } else {
        marks += `<g transform="translate(${col} ${row})">${symbol(kind)}</g>`;
      }
    }
  }
  for (let i = x; i <= x+w; i++) {
    grid += `M${i} ${z}v${d}`;
    if (i < x+w && (i === x || !(i % interval))) {
      numbers += `<text x="${i+.5}" y="${z-m*.32}">${i}</text><text x="${i+.5}" y="${z+d+m*.61}">${i}</text>`;
    }
  }
  for (let j = z; j <= z+d; j++) {
    grid += `M${x} ${j}h${w}`;
    if (j < z+d && (j === z || !(j % interval))) {
      numbers += `<text x="${x-m*.5}" y="${j+.5+axis*.34}">${j}</text><text x="${x+w+m*.5}" y="${j+.5+axis*.34}">${j}</text>`;
    }
  }
  const cols = w+2*m, rows = d+2*m;
  const areas = kinds.filter(k => groups[k]).map(k => `<path d="${groups[k]}" fill="${colors[k]}"/>`).join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${x-m} ${z-m} ${cols} ${rows}" style="width:${cols*pitch}${unit};height:${rows*pitch}${unit}" preserveAspectRatio="xMidYMid meet" text-anchor="middle" font-family="ui-monospace, monospace">
    ${areas}
    <path fill="none" stroke="#809a9e" stroke-width="${sw}" d="${grid}"/>
    <rect x="${x}" y="${z}" width="${w}" height="${d}" fill="none" stroke="#123543" stroke-width="${2*sw}"/>
    <g font-size=".325" font-weight="600">${marks}</g>
    <g font-size="${axis}" font-weight="650" fill="#254651">${numbers}
      <text x="${x+w+m*.48}" y="${z-m*.32}" fill="#874619">X→</text>
      <text x="${x-m*.51}" y="${z+d+m*.61}" fill="#874619">Z↓</text>
      <text x="${x-m*.51}" y="${z-m*.32}">↑${t("north")}</text>
    </g>
    ${print ? "" : '<g id="cursor" fill="none"><rect x=".04" y=".04" width=".92" height=".92" stroke="white" stroke-width=".15"/><rect x=".04" y=".04" width=".92" height=".92" stroke="#b23e16" stroke-width=".085"/></g>'}
  </svg>`;
}
function advice(cell,x,z) {
  if (cell.id === "create_waterparked:fixture_frame") return "frame";
  if (cell.kind === "source" && plan.id === "whirlpool_cove") {
    if (layer.y === 2) return "coveWell";
    if (layer.y === 4) return "coveWheel";
  }
  if (cell.kind === "source" && layer.y === 4 && ["oxbow","ball_return"].includes(plan.id)) return "wheel";
  if (plan.id === "cannon_pool") {
    if (cell.kind === "source" && layer.y === 1) return "cannonWell";
    if (cell.kind === "source" && x === 5 && z === 8) return "cannonBall";
    if (cell.id === "create:hand_crank") return "cannonCrank";
    if (cell.id === "minecraft:lever" || cell.id === "create_waterparked:water_cannon_medium") return "cannonFire";
  }
  if (plan.id === "river_landing") {
    if (cell.kind === "source" && z >= 18) return "landingIntake";
    if (cell.id === "create:water_wheel" || (cell.kind === "source" && z === 1)) return "landingWheel";
    if (cell.id === "create_waterparked:brass_current_jet") return "landingCurrent";
    if (cell.id === "create_waterparked:brass_raft_dock") return "landingDock";
    if (cell.id === "create_waterparked:mooring_jet_medium" || (cell.kind === "source" && x === 8 && z === 14)) return "landingBerth";
    if (cell.id === "minecraft:lever") return "landingPass";
  }
  if (plan.id === "divers_ascent") {
    if (cell.kind === "drain") return "diveDrain";
    if (cell.id === "create:pulse_extender") return "divePulse";
    if (cell.id === "create_waterparked:bubble_lift_medium" || (x === 11 && z === 4 && cell.kind === "source")) return "diveLift";
  }
  if (plan.id === "sweeper_pool") {
    if (cell.kind === "drain") return x === 6 ? "floatDrain" : "sweepDrain";
    if (cell.id === "minecraft:lever") return x === 1 ? "pumpSwitch" : "sweepSwitch";
  }
  if (!plan.wet.length) return "noWater";
  if (!layer.targets.length) return "dryLayer";
  if (plan.id === "water_polo" && cell.kind === "drain") return "poloDrain";
  if (group(cell.kind) === "service") return cell.kind;
  if (cell.id === "create_waterparked:brass_swim_hoop") return "hoop";
  if (cell.kind === "logged") return "loggedTip";
  if (plan.id === "splashgate") return "gateWheel";
  return "sourceTip";
}

function select(index,scroll=true) {
  selected = index;
  const [x,z] = xz(index), cell = layer.grid[index];
  $("coords").textContent = `X ${pad(x)}  Y ${pad(layer.y)}  Z ${pad(z)}`;
  $("type").textContent = t(group(cell.kind));
  $("block").textContent = cell.name[lang];
  $("advice").textContent = t(advice(cell,x,z));
  $("cursor").setAttribute("transform", `translate(${x} ${z})`);
  if (!scroll) return;
  const viewport = $("viewport");
  const box = viewport.getBoundingClientRect(), pos = $("cursor").getBoundingClientRect();
  if (pos.left < box.left || pos.right > box.left+viewport.clientWidth)
    viewport.scrollLeft += pos.left-box.left+(pos.width-viewport.clientWidth)/2;
  if (pos.top < box.top || pos.bottom > box.top+viewport.clientHeight)
    viewport.scrollTop += pos.top-box.top+(pos.height-viewport.clientHeight)/2;
}
function render() {
  const w = $("viewport").clientWidth - 26, d = $("viewport").clientHeight - 26;
  const pitch = Math.max(2,Math.min(51,(w-64)/width(),(d-64)/depth(),w/(width()+2.4),d/(depth()+2.4)));
  const scale = Math.max(labeled() ? 34 : 2,pitch);
  $("map").innerHTML = draw(layer,region(),scale*zoom,false);
  $("out").disabled = zoom <= 1;
  $("in").disabled = zoom >= 4;
  select(selected);
}

function showLayer(y,focus) {
  layer = plan.layers[y];
  selected = focus ?? layer.targets[0] ?? layer.grid.findIndex(cell => cell.kind !== "air");
  if (selected < 0) selected = 0;
  for (const button of $("levels").children) {
    button.classList.toggle("current",+button.value === y);
    button.setAttribute("aria-pressed",+button.value === y);
  }
  $("levelTitle").textContent = `Y ${pad(y)}`;
  $("map").setAttribute("aria-label",plan.name[lang] + ", Y " + y);
  $("next").disabled = !plan.wet.length;
  $("all").disabled = !plan.wet.length;
  if (!plan.wet.length) $("all").checked = false;
  legend($("legend"),layer.counts);
  pageCount();
  render();
}
function openPlan(id,y,index) {
  plan = decode(plans.find(item => item.id === id) || plans.find(item => item.id === "float_crossing") || plans[0]);
  $("site").value = plan.id;
  $("siteTitle").textContent = plan.name[lang];
  $("index").textContent = `${pad($("site").selectedIndex+1)} / ${plans.length}`;
  $("size").textContent = plan.size.join(" × ");
  $("download").textContent = plan.id + ".nbt";
  $("download").href = `./${plan.site}/${plan.id}.nbt`;
  $("instructions").href = `./${plan.site}/README.md`;
  $("levels").replaceChildren();
  for (const floor of plan.layers) {
    const button = document.createElement("button");
    button.value = floor.y;
    button.textContent = pad(floor.y);
    button.title = "Y " + floor.y + (floor.targets.length ? " · " + t("marked") : "");
    button.setAttribute("aria-label",button.title);
    if (floor.targets.length) button.className = "wet";
    button.onclick = () => showLayer(floor.y);
    $("levels").append(button);
  }
  showLayer(y ?? plan.wet[0]?.y ?? 0,index);
  showBill();
}

function translate(language) {
  lang = language;
  document.documentElement.lang = lang ? "en" : "zh-CN";
  document.title = t("title") + " · Waterparked";
  $("zh").setAttribute("aria-pressed",!lang);
  $("en").setAttribute("aria-pressed",!!lang);
  document.querySelectorAll("[data-t]").forEach(el => el.textContent = t(el.dataset.t));
  document.querySelectorAll("[data-help]").forEach(el => {
    el.title = t(el.dataset.help);
    el.setAttribute("aria-label",el.title);
  });
  $("site").replaceChildren(...plans.map(p => new Option(p.name[lang],p.id)));
  openPlan(plan?.id ?? location.hash.slice(1),layer?.y,selected);
}

// In labelled mode split wide or long plans into neighbouring sheets of 10 mm cells.
// Otherwise fit each complete layer to the same whole-plan scale.
function pages() {
  const floors = $("all").checked && plan.wet.length ? plan.wet : [layer];
  const pitch = labeled() ? 10 : Math.floor(100*Math.min(14,
    252/width(),128/depth(),268/(width()+2.4),144/(depth()+2.4)))/100;
  const stepX = labeled() ? 25 : width();
  const stepZ = labeled() ? 13 : depth();
  const sheets = [];
  for (const floor of floors) {
    for (let z = 0; z < depth(); z += stepZ) {
      for (let x = 0; x < width(); x += stepX) {
        // Keep a full dry layer if requested, but do not waste paper on dry
        // tiles of a water layer. Every filled cell is on exactly one sheet.
        if (floor.targets.length && !floor.targets.some(index => {
          const [col,row] = xz(index);
          return col >= x && col < x+stepX && row >= z && row < z+stepZ;
        })) continue;
        sheets.push({floor, pitch, box:{x, z, w:Math.min(stepX,width()-x), d:Math.min(stepZ,depth()-z)}});
      }
    }
  }
  return sheets;
}
const measure = pitch => lang ? `${pitch} mm per block` : `每格 ${pitch} mm`;
function pageCount() {
  const sheets = pages(), suffix = t(sheets.length === 1 ? "one" : "page");
  $("pages").textContent = `A4 · ${sheets.length} ${suffix} · ${measure(sheets[0].pitch)}`;
}
function preparePrint() {
  const sheets = pages();
  $("sheets").replaceChildren();
  sheets.forEach(({floor,pitch,box},i) => {
    const {x,z,w,d} = box;
    const paper = document.createElement("article");
    paper.className = "sheet";
    paper.innerHTML = `<div class="sheethead"><b></b><span>Y ${pad(floor.y)}　·　X ${x}–${x+w-1}　·　Z ${z}–${z+d-1}</span>
      <span>${t("printTip")} · ${measure(pitch)}</span></div>
      <div class="sheetmap">${draw(floor,box,pitch,true)}</div>
      <div class="sheetkey"><strong>${t("units")}</strong></div>
      <div class="sheetfoot"><span>${t("origin")}</span><b>Waterparked　${i+1} / ${sheets.length}</b></div>`;
    paper.querySelector(".sheethead b").textContent = plan.name[lang];
    const key = paper.querySelector(".sheetkey");
    const title = key.firstChild;
    legend(key,floor.counts);
    key.prepend(title);
    $("sheets").append(paper);
  });
}

$("zh").onclick = () => translate(0);
$("en").onclick = () => translate(1);
$("site").onchange = () => {
  zoom = 1;
  openPlan($("site").value);
  location.hash = plan.id;
};
window.addEventListener("hashchange",() => {
  if (location.hash.slice(1) !== plan.id) {
    zoom = 1;
    openPlan(location.hash.slice(1));
  }
});
$("next").onclick = () => {
  const next = layer.targets.find(index => index > selected);
  if (next !== undefined) select(next);
  else showLayer((plan.wet.find(floor => floor.y > layer.y) || plan.wet[0]).y);
};
$("map").onclick = event => {
  const svg = $("map").firstElementChild;
  const point = new DOMPoint(event.clientX,event.clientY).matrixTransform(svg.getScreenCTM().inverse());
  const x = Math.floor(point.x), z = Math.floor(point.y);
  if (x >= 0 && x < width() && z >= 0 && z < depth()) select(indexAt(x,z),false);
};
$("map").onkeydown = event => {
  if (event.ctrlKey || event.metaKey || event.altKey) return;
  const [x,z] = xz(selected);
  switch(event.key) {
    case "ArrowLeft": select(indexAt(Math.max(x-1,0),z)); break;
    case "ArrowRight": select(indexAt(Math.min(x+1,width()-1),z)); break;
    case "ArrowUp": select(indexAt(x,Math.max(z-1,0))); break;
    case "ArrowDown": select(indexAt(x,Math.min(z+1,depth()-1))); break;
    case "PageUp": showLayer(Math.min(layer.y+1,plan.layers.length-1),selected); break;
    case "PageDown": showLayer(Math.max(layer.y-1,0),selected); break;
    case "Enter": $("next").click(); break;
    default: return;
  }
  event.preventDefault();
};
$("labels").onchange = () => {zoom = 1; render(); pageCount();};
$("all").onchange = pageCount;
$("in").onclick = () => {zoom = Math.min(4,zoom*1.4); render();};
$("out").onclick = () => {zoom = Math.max(1,zoom/1.4); render();};
$("fit").onclick = () => {
  zoom = 1;
  render();
  pageCount();
};
$("print").onclick = () => window.print();
window.addEventListener("beforeprint",() => printBill ? prepareBill() : preparePrint());
window.addEventListener("afterprint",() => {printBill=false; $("sheets").replaceChildren();});
// Local to this page, keyed by schematic and registry ID. No storage permissions
// or server needed, and translated names are never used as inventory keys.
const packed = new Map();
let printBill = false;
const supplies = () => Object.entries(plan.stock);
const stock = () => packed.get(plan.id);
const quantity = () => supplies().reduce((sum,[,n]) => sum+n,0);
function splitStacks(count,limit) {
  const stacks = Math.floor(count/limit), remainder = count%limit;
  if (!stacks) return "";
  return stacks + " × " + limit + (remainder ? " + " + remainder : "");
}
function totals() {
  const slots = supplies().reduce((sum,[id,n]) => sum+Math.ceil(n/items[id].limit),0);
  return [supplies().length+" "+t("kinds"), quantity()+" "+t("count"), (lang ? "" : "占 ")+slots+" "+t("slots"),
    plan.shots+" "+t("shots"), Math.ceil(plan.shots/400)+" "+t("powder")].join(" · ");
}
function updateBill() {
  const ready = supplies().reduce((sum,[id,n]) => sum+(stock().has(id) ? n : 0),0);
  $("progress").textContent = t("unitsReady")+" "+ready+" / "+quantity()+" "+t("count");
  $("ready").hidden = !($("missing").checked && ready === quantity());
  $("reset").disabled = !ready;
  for (const row of $("materials").children) row.hidden = $("missing").checked && row.firstChild.checked;
}
function stockRow(id,n,paper) {
  const item = items[id];
  const row = document.createElement(paper ? "div" : "label");
  row.className = "material";
  const tick = document.createElement(paper ? "span" : "input");
  if (paper) tick.textContent = stock().has(id) ? "✓" : "";
  else {
    tick.type = "checkbox";
    tick.checked = stock().has(id);
    tick.onchange = () => {
      if (tick.checked) stock().add(id); else stock().delete(id);
      updateBill();
    };
  }
  const text = document.createElement("div");
  text.textContent = item.name[lang];
  const code = document.createElement("small");
  code.textContent = id;
  text.append(code);
  const amount = document.createElement("b");
  amount.textContent = n;
  const breakdown = document.createElement("small");
  breakdown.textContent = splitStacks(n,item.limit);
  amount.append(breakdown);
  row.append(tick,text,amount);
  return row;
}
function showBill() {
  if (!packed.has(plan.id)) packed.set(plan.id,new Set());
  $("capacity").textContent = totals();
  $("materials").replaceChildren(...supplies().map(([id,n]) => stockRow(id,n,false)));
  updateBill();
}
function prepareBill() {
  const all = supplies().filter(([id]) => !$("missing").checked || !stock().has(id));
  const perPage = 26;
  const count = Math.max(1,Math.ceil(all.length/perPage));
  $("sheets").replaceChildren();
  for (let page = 0; page < count; page++) {
    const paper = document.createElement("article");
    paper.className = "sheet supplysheet";
    paper.innerHTML = '<div class="sheethead"><b></b><span></span></div><div class="list"></div><div class="sheetfoot"><span></span><b></b></div>';
    paper.querySelector(".sheethead b").textContent = plan.name[lang] + " · " + t("bill");
    paper.querySelector(".sheethead span").textContent = totals();
    const list = paper.querySelector(".list");
    for (const [id,n] of all.slice(page*perPage,(page+1)*perPage)) list.append(stockRow(id,n,true));
    if (!all.length) list.textContent = t("ready");
    paper.querySelector(".sheetfoot span").textContent = $("progress").textContent;
    paper.querySelector(".sheetfoot b").textContent = "Waterparked · " + plan.id + ".nbt　" + (page+1) + " / " + count;
    $("sheets").append(paper);
  }
}
$("missing").onchange = updateBill;
$("reset").onclick = () => {stock().clear(); showBill();};
$("printBill").onclick = () => {printBill = true; window.print();};

translate(0);
new ResizeObserver(() => {if ($("viewport").clientWidth) render();}).observe($("viewport"));
