# 项目文档索引（xxx · 软件工程）

> 一分钟上手：先看 `01` 了解系统长什么样 → `02` 确认技术选型 → `03` 是能直接拿去做实验七的用例规约 →
> `diagrams/exports/` 里是 9 张图的成品（PNG + SVG），另有 3 张报告用上传图（JPG），源文件在 `diagrams/`。

---

## 一、文档清单

| 文件 | 内容 | 什么时候用 |
|---|---|---|
| `01-系统总体框架与三端用例.md` | 系统定位、系统边界、四层架构、10 个模块 × 4 角色权限矩阵、20 个数据实体、**公共/学生/教师/家长/管理员五类用例编号清单（UC-C/S/T/P/A）**、三条业务主线、非功能需求、与八次实验的对接表 | 实验一交付与答辩主线；实验二~八的引用基线 |
| `02-决策记录与后端选型.md` | 团队已拍板的 9 条决策（D1~D9）、**后端技术栈六维对比与推荐**、技术栈清单、本地 MySQL 起步方式、**30 张数据库表清单（含字段与分批）**、八次实验执行映射与冲刺范围 | 确定后端框架时；实验三建表、实验四分工、实验五~六冲刺 |
| `03-用例规约明细.md` | 全部 P0 用例的完整规约（主流程 + **异常流** + 业务规则 + 关联实体 + `→ 测试要点`），以及等价类/边界值/安全测试素材表 | 实验一附需求文档；实验二画顺序图；**实验七直接取测试用例** |
| `04-实验待办清单.md` | 老师任务书**八次实验 + 工具链 + 考核方式**与本项目现状的逐项对照，P0/P1/P2 待办清单（含验收标准与依赖）、关键路径与建议排期 | **每次开工前先看这份**；实验三~八的推进主线 |
| `05-团队分工与协作规范.md` | 团队分工（按模块切、含实际提交统计）、5 个里程碑的定义与规则、优先级/类型标签规范、Issue 标题与正文模板、分支与提交规范、看板状态流转与关闭前自检 | 交实验四、团队协作留痕 |
| `diagrams/README-drawio使用说明.md` | 9 张 `.drawio` 怎么打开、怎么改、怎么导出到 Word、常见问题、参考实现的参数速查表 | 每个要改图 / 交报告的队友都该看一遍 |
| `图集预览.html` | **双击即可在浏览器一页看全 12 张图**（9 张正式图 + 3 张报告用上传图，含说明与下载链接） | 交给老师前自查、给组员看进度 |
| `reports/实验2-报告正文.md` | 实验二报告正文（Markdown 版，便于复用/粘贴）；同目录还有已填写的 `.doc` | 交报告、复用文案 |
| `_archive/README.md` | 历史版本与备份台账（含一次备份事故的复盘） | 需要回看旧版时 |

## 二、图清单

正式图在 `docs/diagrams/`（源文件）+ `docs/diagrams/exports/`（PNG / SVG 成品）：

| 编号 | 图 | 成品尺寸 | 对应实验 |
|---|---|---|---|
| 00 | 模块 × 角色权限矩阵 | 1915 × 1435 | 实验一（可作为总览页） |
| 01 | 总体用例图（三端 + 公共模块 + 管理员 + 外部服务） | 4915 × 4025 | **实验一** |
| 02 | 学生端用例图（12 用例 + include + P0/P1；缺 `UC-S-10`、`UC-S-14`） | 2755 × 3695 | **实验一** |
| 03 | 教师端用例图（13 用例 + include + P0/P1，与清单一致） | 2755 × 3955 | **实验一** |
| 04 | 家长端用例图（9 用例，已删除"调整学习计划"；缺 `UC-P-10`） | 2755 × 2915 | **实验一** |
| 05 | 类图（23 个类 + 关系 + AI 服务接口） | 4995 × 3735 | **实验二** |
| 06 | 顺序图：UC-S-05 拍照录题 | 4925 × 3979 | **实验二** |
| 07 | 顺序图：UC-T-06/07 智能组卷与分层布置作业 | 4925 × 4807 | **实验二** |
| 08 | 顺序图：UC-S-01 注册 + UC-C-02 登录 | 4925 × 5195 | 实验二 / **实验七**（登录是测试重点） |
| 09 | 顺序图：学情周报推送与家校协同 | 1407 × 1043（JPG） | 实验二（**上传图**，无源文件、带 ProcessOn 水印） |
| 10 | 顺序图：学生登录与成绩查询 | 777 × 1137（JPG） | 实验二（**上传图**，无源文件、带 ProcessOn 水印） |
| 11 | 顺序图：教师端班级管理 | 2503 × 1675（JPG） | 实验二（**上传图**，无源文件、带 ProcessOn 水印） |

> **01 / 05 / 06 / 07 / 08 采用团队人工精修版（V1.2）**，与 `diagrams/_reference/` 中的源文件一致。
> 不要用生成脚本覆盖正式图：脚本产物会写进 `diagrams/_script-generated/`（带 `regen-` 前缀）。
>
> ⚠ **09~11 是 2026-09-23 由成员上传的网图**（`tools/_prep-report-assets.js` 从 harness 附件目录归档而来），
> 既没有 `.drawio` 源文件、也带 ProcessOn 免费版平铺水印，且 09 的图内画了"家长与 AI 互动"，
> 与决策 **D1/D2**（家长端只读、AI 答疑归学生端）冲突。若报告需重交或评优，建议按 06/07/08 的风格重画。

> ⚠ **三张分图没有画全 `01` 文档里的 51 条用例**（`01-总体用例图.drawio` 是齐的，缺的是分图）：
>
> | 分图 | 图上用例数 | `docs/01` 清单 | 图上缺哪几条 |
> |---|---|---|---|
> | `02-学生端用例图` | 12 | 14 | `UC-S-10 执行学习计划与打卡`、`UC-S-14 学习数据与成长档案` |
> | `03-教师端用例图` | 13 | 13 | 无（完整） |
> | `04-家长端用例图` | 9 | 10 | `UC-P-10 消息反馈` |
>
> 缺的 3 条都是 P1/P2 低优先级，不影响实验一交付；但若实验七/八要按用例逐条验收，建议补齐后重新导出。

## 三、目录结构

```
项目根
├── README.md                     ← 总览（项目说明 / 结构 / 当前状态）
├── docs/
│   ├── README.md                 ← 本文件（文档与图索引）
│   ├── 01-系统总体框架与三端用例.md   ← ★ UC 编号唯一权威源
│   ├── 02-决策记录与后端选型.md
│   ├── 03-用例规约明细.md
│   ├── 04-实验待办清单.md            ← 任务书验收对照 + 待办 + 排期
│   ├── 图集预览.html              ← 12 张图一页看全
│   ├── diagrams/
│   │   ├── 00~08-*.drawio        ← 正式图源文件（9 个）
│   │   ├── exports/              ← 正式图 PNG + SVG（18 个）+ 上传图 JPG（3 个）
│   │   ├── _reference/           ← 人工精修版源文件（正式图取自这里）
│   │   ├── _script-generated/    ← 历史产物：脚本生成的版本（不参与交付）
│   │   └── README-drawio使用说明.md
│   └── reports/                  ← 实验二报告（.doc 已填写 + 正文 .md）
├── tools/
│   ├── export-images.ps1         ← 正式图 → PNG + SVG
│   ├── export-reference.ps1      ← 参考版 → 图片
│   ├── check-drawio.js           ← 自检：XML 合法性 / 越界 / 重叠 / 断头线
│   ├── check-sql.js              ← 自检：表/列唯一性、外键引用、INSERT 列数
│   ├── check-seed.js             ← 自检：seed 与 schema 的一致性（算不平的那类错）
│   ├── check-coverage.js         ← 自检：51 条用例 → 30 张表 覆盖度
│   ├── check-uc-ids.js           ← 自检：UC 编号一致性（docs/01 为权威源）
│   ├── check-entity-schema.js    ← 自检：后端实体 ↔ schema.sql 表名/字段一致性
│   ├── use-reference-diagrams.js ← 用参考版覆盖正式图（换版用）
│   └── drawio-legacy/            ← 归档：早期用代码批量出图的生成器
├── sql/                          ← schema.sql / catalog.sql / seed.sql / README.md
├── _archive/                     ← 历史版本与备份台账
└── _temp/                        ← requirements/（原始材料）+ report/（报告流水线中间产物）
```

## 四、常用命令

```powershell
cd C:\ai-error-collection-and-personalized-study-plan-system

# 1) 导出正式图为 PNG（2 倍）+ SVG
powershell -ExecutionPolicy Bypass -File tools\export-images.ps1

# 2) 改完图先自检（XML 合法性 / 越界 / 重叠 / 断头线）
node tools\check-drawio.js

# 3) 用参考版覆盖正式图（只在需要换版时用）
node tools\use-reference-diagrams.js

# 4) 六个自检脚本（改完 SQL / 图 / 用例 / 实体后必跑，都不需要连数据库）
node tools\check-drawio.js
node tools\check-sql.js
node tools\check-seed.js
node tools\check-coverage.js
node tools\check-uc-ids.js
node tools\check-entity-schema.js

# 5) 研究/二次开发生成器（产物进 _script-generated/，不动正式图）
node tools\drawio-legacy\diagrams.js
node tools\drawio-legacy\sequence-diagrams.js
node tools\drawio-legacy\build-seq-login.js

# 6) 报告流水线（需要本机装 Word；纯 ASCII 脚本）
node tools\_prep-report-assets.js                                  # 收集配图到 _temp\report\img
powershell -ExecutionPolicy Bypass -File tools\_report-resize.ps1  # 压到 300 DPI
powershell -ExecutionPolicy Bypass -File tools\_report-fill2.ps1   # 按 content.txt 填充正文
powershell -ExecutionPolicy Bypass -File tools\_report-verify.ps1  # 校验图片是否超出版心
node tools\_deliver-report.js                                      # 备份 → 写桌面 → 存档 → 出 Markdown
```

> ⚠️ PowerShell 脚本一律保持**纯 ASCII**：PowerShell 5.1 在无 BOM 时按 GBK 读 `.ps1`，中文会乱码导致语法错误。

## 五、当前状态与下一步

**已完成**
- 两份原始材料（老师八次实验任务书 + 你们的可行性分析报告）已完整解读，含原 4 张用例图的逐张比对。
- 9 条团队决策写入文档并落到图上（家长只读、绑定上限 3 位、题库拆分、技术栈方向等）。
- 9 张正式图：结构自检 0 问题 + XML 权威校验全部合法。
- 18 个成品图片（PNG 2 倍 + SVG）导出完毕，`图集预览.html` 可一页查阅。
- **实验二已交付**：23 类类图 + 6 张顺序图 + 已填写报告（`reports/`）。
- **实验三数据库部分已交付**：30 张表建表 SQL + 演示数据；四个自检脚本全绿（用例覆盖 **51/51**）。
- **UC 编号已统一**：以 `01` 文档为唯一权威源（与已交付的 `01-总体用例图.drawio` 逐条一致），
  `03` 文档、`sql/README.md`、`tools/check-coverage.js` 原有的错位编号已全部回改。
- 项目目录已整理：正式图 / 成品 / 参考版 / 历史产物 / 生成脚本 各自归位，文件名不再互相冲突。

**待你们确认**
1. **后端框架**：`02` 文档第 2.3 节推荐 **A（Java 17 + Spring Boot 3 + MyBatis-Plus + MySQL）**，备选 B（Flask）。确认后产出前后端目录结构与接口清单。
2. `03` 文档第六节列的 5 个缺口（主观题判分规则、家长关系类型、可见范围默认值、通知渠道、数据保留策略）。

**接下来可以做**
- 实验三收尾：ER 图（`.drawio`）+ 6 个高保真原型页
- 实验四：`git init` + Git 工作流说明 + 按用例编号生成的 Issue 清单模板
- 前后端项目脚手架（Vue 单仓库 + Spring Boot 分层骨架，含 Mock 的 OCR / AI 接口）
