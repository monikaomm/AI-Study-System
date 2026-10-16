# 用例图 / 类图 / 顺序图 .drawio 使用说明

> 本文件说明 `docs/diagrams/` 下 9 张图的源文件怎么打开、怎么改、怎么导出到实验报告。
> 这些是**可编辑的源文件**（不是图片），推荐用 [draw.io 桌面版](https://github.com/jgraph/drawio-desktop/releases) 或 https://app.diagrams.net 打开。
> 导出好的 PNG / SVG 在 `docs/diagrams/exports/`；打开 `docs/图集预览.html` 可一页看全。

---

## 〇、目录结构（先看这个）

```
docs/diagrams/
├── 00-角色与模块权限矩阵.drawio     ← 正式图（9 张，唯一权威版本）
├── 01-总体用例图.drawio
├── 02-学生端用例图.drawio
├── 03-教师端用例图.drawio
├── 04-家长端用例图.drawio
├── 05-类图.drawio
├── 06-顺序图-拍照录题.drawio
├── 07-顺序图-智能组卷.drawio
├── 08-顺序图-注册登录.drawio
├── exports/                        ← 正式图的 PNG + SVG（18 个文件，2 倍分辨率）
├── _reference/                     ← 人工精修版源文件（01/05/06/07/08），正式图即取自这里
└── _script-generated/              ← 历史产物：脚本自动生成的版本（仅供参考，不参与交付）
```

**三条规矩**
1. **正式图只放根目录**，文件名固定为 `NN-名称.drawio`；
2. **生成脚本的产物一律进 `_script-generated/`**，文件名带 `regen-` / `script-` / `firstpass-` 前缀，
   绝不与正式图同名 —— 生成脚本已强制这一点（`tools/drawio-legacy/*.js`）；
3. 要改正式图，直接用 draw.io 打开根目录那个文件改，改完重新导出（见第五节）。

---

## 一、文件清单

| 文件 | 内容 | 用途 |
|---|---|---|
| `00-角色与模块权限矩阵.drawio` | 10 个模块 × 4 个角色的权限矩阵（✔ / △ / —） | 总览页、答辩时讲"谁能干什么" |
| `01-总体用例图.drawio` | 三端 + 公共模块 + 管理员 + 外部服务的系统边界总图 | **实验一核心交付物** |
| `02-学生端用例图.drawio` | 学生 12 个用例 + include 子用例 + P0/P1 标注 | 实验一交付物 / 实验二输入 |
| `03-教师端用例图.drawio` | 教师 13 个用例 + include 子用例 | 同上 |
| `04-家长端用例图.drawio` | 家长 9 个用例（已删除"调整学习计划"） | 同上 |
| `05-类图.drawio` | 23 个类 + 关键关系（含 AI 服务接口） | **实验二交付物** |
| `06-顺序图-拍照录题.drawio` | UC-S-05 拍照录题消息时序（错误闭环主线入口） | **实验二交付物** |
| `07-顺序图-智能组卷.drawio` | UC-T-06/07 智能组卷 + 分层布置作业消息时序 | **实验二交付物** |
| `08-顺序图-注册登录.drawio` | UC-S-01 注册 + UC-C-02 登录消息时序 | 实验二 / **实验七**（登录是测试重点） |

> 用例图已标注优先级：**P0**（实验五~六冲刺必须交付）、**P1**（冲刺后补齐）、**P2**（实验八前收尾）。
> 类图配色：蓝＝实体类、橙＝错题核心实体、绿＝关系类、紫＝AI 能力接口。顺序图右侧黄色便签是"业务规则 / 异常流"。
> **01 / 05 / 06 / 07 / 08 为团队人工精修版（V1.2）**，与 `_reference/` 中的源文件一致，请勿用脚本覆盖。

### 已导出的图片（`docs/diagrams/exports/`）

每张 `.drawio` 都已导出为 **PNG（2 倍分辨率）+ SVG（矢量）**，共 18 个文件：

| 图片（`.png` / `.svg`） | PNG 尺寸 | 用途 |
|---|---|---|
| `exports/00-角色与模块权限矩阵` | 1915 × 1435 | 实验一总览，可直接贴进报告 |
| `exports/01-总体用例图` | 4915 × 4025 | **实验一核心图** |
| `exports/02-学生端用例图` | 2755 × 3695 | 实验一 |
| `exports/03-教师端用例图` | 2755 × 3955 | 实验一 |
| `exports/04-家长端用例图` | 2755 × 2915 | 实验一 |
| `exports/05-类图` | 4995 × 3735 | 实验二 |
| `exports/06-顺序图-拍照录题` | 4925 × 3979 | 实验二 |
| `exports/07-顺序图-智能组卷` | 4925 × 4807 | 实验二 |
| `exports/08-顺序图-注册登录` | 4925 × 5195 | 实验二 / 实验七 |

## 二、三种打开方式（任选其一）

### 方式 A：draw.io 网页版（零安装，最省事）
1. 浏览器打开 https://app.diagrams.net
2. 首次进入若提示保存位置，选 **Device（设备）** —— 这样文件只存在本地，不上传云端。
3. 顶部菜单 **File → Open from → Device**（或直接 `Ctrl+O`），选择 `.drawio` 文件。
4. 打开后即可编辑；保存用 **File → Save**（`Ctrl+S`），会写回你磁盘上的同名文件。

### 方式 B：draw.io 桌面版（推荐，交实验报告最稳）
1. 下载安装：https://github.com/jgraph/drawio-desktop/releases （Windows 选 `draw.io-x.y.z-windows-installer.exe`）。
2. 安装后双击 `.drawio` 文件即可直接打开（会关联文件类型）。
3. 桌面版不需要联网、不怕刷新丢内容，适合临交报告前改图。

### 方式 C：VS Code 插件（想边写代码边改图）
1. VS Code 安装扩展 **Draw.io Integration**（发布者 Henning Dieterichs）。
2. 直接点开 `.drawio` 文件即可在编辑器内可视化编辑，`Ctrl+S` 保存。

---

## 三、怎么改图（常见 4 个操作）

| 想做什么 | 操作 |
|---|---|
| 改文字 | 双击图形 → 直接输入；`Shift+Enter` 换行 |
| 改颜色 | 选中图形 → 右侧 **Style** 面板 → Fill / Line 取色 |
| 加一条 include 连线 | 从主用例椭圆边缘拖出箭头到子用例 → 右侧 Style 把 Line 设为 **Dashed**，并把标签写成 `«include»` |
| 加一个用例 | 复制一个已有椭圆（`Ctrl+D`）→ 改文字 → 拖到合适位置 |

**注意**：`01-总体用例图.drawio` 里三个角色泳道和系统边界是**容器**（swimlane）。把图形拖进容器内会变成它的子元素，移动容器时子元素会跟着走 —— 这是刻意的，方便整体挪动。

---

## 四、导出到实验报告（老师要的是图，不是源文件）

1. **File → Export as → PNG**（或 SVG / PDF）
   - 勾选 **Transparent Background** 可去掉白底（Word 里更干净）
   - **Zoom** 填 `200%`~`300%`，否则打印会糊
   - **Border Width** 填 `10` 左右，留点白边
2. SVG 体积小、放大不失真，插进 Word 后仍可缩放，**推荐用于报告**；PNG 兼容性最好。
3. 插入 Word 后建议给图加题注，例如：`图 1  AI 智能错题整理系统总体用例图`，并在正文里引用"如图 1 所示"。

---

## 五、批量导出与二次生成

### 1. 一次性把 9 张正式图导成 PNG + SVG
直接用项目里的脚本（已按本机路径配好，输出到 `docs/diagrams/exports/`）：

```powershell
cd C:\ai-error-collection-and-personalized-study-plan-system
powershell -ExecutionPolicy Bypass -File tools\export-images.ps1
```

### 2. 改正式图只有一种姿势：**用 draw.io 直接改**
正式图（根目录那 9 个 `.drawio`）是**人工精修版**，改完 `Ctrl+S` 覆盖，然后重新跑上面的导出脚本即可。

> ⚠️ **不要**用生成脚本去"重新生成"正式图。生成脚本的产物一律写到
> `_script-generated/` 并带 `regen-` 前缀（脚本里已强制），不会覆盖正式图。

### 3. 生成脚本（tools/drawio-legacy/）现在的作用
仅作**归档与参考**：记录了早期用代码批量出图的思路与参数，产物进 `_script-generated/`。
如需研究或二次开发可以跑：

```powershell
node tools/drawio-legacy/diagrams.js            # 5 张用例图 -> _script-generated/regen-00~04
node tools/drawio-legacy/sequence-diagrams.js   # 类图 + 顺序图 -> _script-generated/regen-05~07
node tools/drawio-legacy/build-seq-login.js     # 注册/登录顺序图 -> _script-generated/regen-08
```

| 文件 | 作用 |
|---|---|
| `drawio-legacy/build-drawio.js` | drawio 生成器：形状样式与 XML 拼装（含 stackBox 行式容器） |
| `drawio-legacy/diagrams.js` | 5 张用例图的图定义 |
| `drawio-legacy/sequence-diagrams.js` | 类图与 2 张顺序图的图定义 |
| `drawio-legacy/build-seq-login.js` | 注册/登录顺序图的图定义 |
| `use-reference-diagrams.js` | 用 `_reference/` 里的版本覆盖正式图（换版用） |

### 4. 自检脚本能查出什么
`node tools/check-drawio.js` 会报告：
- **XML 是否合法**（属性值里不允许出现裸 `<` `>` 或换行——最容易踩的坑，见第七节）
- 有没有重复 id
- 元素是否超出画布（打印被裁掉）
- 同层图形/文字是否重叠（顺序图跳过，标签跨激活条属正常）
- 连线两端是否指向存在的元素（断头线）

另外可以用真正的 XML 解析器做一次权威校验（PowerShell 一行）：
```powershell
cd docs\diagrams
Get-ChildItem *.drawio | ForEach-Object {
  try { (New-Object System.Xml.XmlDocument).Load($_.FullName); "OK   $($_.Name)" }
  catch { "FAIL $($_.Name)  $($_.Exception.Message)" }
}
```

---

## 六、常见问题

| 现象 | 原因 / 解决 |
|---|---|
| **打开后图形严重错位、节点消失** | 文件 XML 非法（属性值里有裸 `<`）。在 draw.io 里删掉出问题的那个形状的文字重输，或用 `_script-generated/` 里的版本对照；改完跑一次 `node tools/check-drawio.js` |
| 打开后视野在空白处、要手动滚回去 | `mxGraphModel` 的 `dx` / `dy` 是打开时的滚动位置，必须是 0（`Ctrl+Shift+H` 可先适应页面） |
| 中文显示成方块 | draw.io 里 **Extras → Configuration → 字体**，或改用桌面版；导出 PDF 时勾 "Embed Fonts" |
| 打开后图很小 / 要缩放 | `Ctrl+Shift+H`（Fit Page）适应窗口 |
| 提示"文件已损坏" | 文件被非 UTF-8 编辑器改过。对照 `_reference/` 里的同名文件恢复 |
| 导出后 `exports/` 里少图 | 只导出根目录的 `*.drawio`；`_reference/` 与 `_script-generated/` 不参与导出（脚本已限定） |
| 队友看不到我的修改 | `.drawio` 是文本文件，放进 Git 仓库即可；实验四要求提交到 GitHub/Gitee |

---

## 七、踩过的坑（写给后面维护的人）

这两个问题都真的发生过，改图/改生成脚本时务必留意：

### 坑 1：XML 属性值里的裸 `<`
`.drawio` 是 XML。形状文字（`value`）里如果要放 HTML 片段（`<br>` `<b>` 等），**必须写成实体**：

```
value="注册 / 登录&lt;br&gt;[P0]"     ← 正确（XML 合法，draw.io 会渲染成换行）
value="注册 / 登录<br>[P0]"          ← 错误（XML 非法，draw.io 解析失败，图形错位/内容丢失）
```

好消息：**不需要你手工记这件事**。`tools/build-drawio.js` 里的 `labelToValue()` 会自动做
白名单清洗 + 实体转义，调用方在 `diagrams.js` 里照常写 `<br>` 或 `\n` 都行。

### 坑 2：`dx` / `dy` 不是画布尺寸
`<mxGraphModel dx="1400" dy="900">` 里的 `dx/dy` 是**打开文件时的滚动位置**。
如果填得比画布还大，draw.io 一打开就把视口滚到画布外面，看起来就像"图表全乱了"。
导出 PNG/SVG 时导出器会自动 fit 内容，所以**图片正常但编辑器里错乱**是这个原因。
生成器已固定成 `dx="0" dy="0"`。

### 坑 3：形状尺寸按"估算字宽"给，结果文字被撑出方框
draw.io 渲染**中文约 14px/字**（12px 字号）、行高约 22px，比浏览器测量值宽不少。
按 12px/字估算 → 每一行都会多折一次 → 文字溢出方框（"文字不在方框里面"）、
连带的说明文本框会盖到别的泳道上（看起来像"连线乱了、图层错位"）。

**解法（关键）**：**多行内容不要塞进一个固定高度的标签**，改成
「容器 + 子文本行」——`swimlane + childLayout=stackLayout` 做容器，每个属性/方法一行 `text` 子元素。
容器高度 = `startSize(30) + 行数 × 22 (+ 分隔线 8)`，由 `stackBox()` 自动算，**结构上不可能溢出**。
这套做法取自参考实现（见第 8 节），类图与所有多行说明框现在都按它生成。

### 坑 4：顺序图用自动路由，箭头会被激活条带偏
`edgeStyle=orthogonalEdgeStyle` 会把生命线**激活条当成障碍物**，于是箭头绕道、错位、箭头丢失。
顺序图必须 `edgeStyle=none`（直线）+ 显式 `sourcePoint` / `targetPoint`。

### 坑 5：Windows PowerShell 5.1 读 `.ps1` 用 GBK
`tools/export-images.ps1` 必须保持**纯 ASCII**（注释也别写中文），
否则 PowerShell 5.1 在无 BOM 时按 GBK 解码，中文变乱码直接导致语法错误。

---

## 八、参考实现的参数速查（画图时照着套）

团队里另有一版人工精修的 `V1.2` 图，参数经实测验证有效，生成器已全部对齐：

| 元素 | 参数 |
|---|---|
| 用例椭圆（总体图） | `530 × 46`，行距 `56`，标签写成 `**UC-S-01** 注册 / 登录`（编号加粗 + 名称） |
| 泳道 | `590 × 840`，`startSize=34`，标题写成 `学生端（Vue H5）　Actor：学生` |
| 系统边界 | `rounded=0;dashed=1;dashPattern=8 4`，`verticalAlign=top` |
| 类框 | `swimlane + childLayout=stackLayout`，宽 `340`，`startSize=30` |
| 类框属性行 | 每个属性一行 `text` 子元素，高 `22`，`spacingLeft=10`，`fontSize=12`，`overflow=hidden` |
| 类框分隔线 | `line` 形状，高 `8`，颜色跟随类框描边色 |
| 类框高度 | `30 + 属性行数 × 22 + (8 + 方法行数 × 22)` ← 由 `stackBox()` 自动算 |
| 生命线 | `shape=umlLifeline`，宽 `250`，`size=68`（表头高），水平间距 `310` |
| 激活条 | 白底 `14` 宽矩形，`#FFFFFF` 填充 / `#666666` 描边 |
| 消息行距 | `76`；标签 `370 × 30`、`verticalAlign=bottom`、位于箭头上方 `34px` |
| 消息线 | 同步 `endArrow=block;endFill=1`，返回 `endArrow=open;dashed=1;endSize=10`，均 `edgeStyle=none` |
| 自调用 | 三段 `edgeStyle=none` 折线，折出宽度 `70`，回环高度 `34` |
| 说明便签 | `shape=note;size=16;fillColor=#FFF7E0;strokeColor=#D6B656;align=left;spacingLeft=10` |
| 图例框 | `rounded=0;fillColor=#FFFFFF;strokeColor=#D0D0D0;align=left;spacingLeft=10;spacingTop=6` |
| 配色 | 实体类 `#DAE8FC/#6C8EBF`　错题核心 `#FFE6CC/#D79B00`　关联类 `#D5E8D4/#82B366`　AI 接口 `#E1D5E7/#9673A6` |
| 连线 | 关联 `endArrow=none;strokeWidth=1.2`（标注重数）　依赖 `endArrow=block;endFill=0;dashed=1;#9673A6` |
| 字号 | 形状/标签 `12`，容器标题 `13`（加粗），辅助文字 `11` |
