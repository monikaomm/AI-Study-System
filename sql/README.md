# 数据库建表脚本 —— 使用说明与 ER 图生成指引

> **2026-11-02 增量升级**：已有数据库先备份，再按 [迁移说明](migrations/README.md) 执行 `migrate.ps1`；不要重导会清空表的 `schema.sql`。新增报告区间/定时去重/错误次数、方案调整回复和班级学校字段。全新数据库使用当前 `schema.sql`。

> 对应文档：`docs/01-系统总体框架与三端用例.md`（2.5 数据实体）、`docs/03-用例规约明细.md`（异常流与业务规则）
> 对应实验：**实验三（ER 图 + 建表 SQL）**、实验五~六（本地数据库）

## 一、文件说明

| 文件 | 内容 | 用途 |
|---|---|---|
| `create-database.sql` | 建库（`CREATE DATABASE IF NOT EXISTS study_plan`） | 本地首次建库执行一次；云数据库跳过 |
| `schema.sql` | **30 张表**建表语句（59 条外键、16 个唯一键、字段注释、索引）。**不含建库 / USE**，开头会 `DROP TABLE IF EXISTS` 这 30 张表后重建 | 实验三交付物；本地与云端通用 |
| `catalog.sql` | **基础数据**：3 科目、14 知识点、**30 道公共题**（数学 21 / 语文 4 / 英语 5，其中 1 道主观题）及题目-知识点关联 | 任何部署都要导入（包括不要演示数据的正式部署），否则无法建班、练习、标注错题 |
| `seed.sql` | 演示数据：3 账号、班级、教师自建的 1 道班级题（题库合计 **31 题**）、作业/方案/打卡/答疑/消息等。按外键依赖排序，全程开启外键检查；**须在 `catalog.sql` 之后执行** | 建完表立刻有三端可看的数据 |
| `verify.sql` | 80 项检查：结构、种子数据一致性、约束行为（事务内执行后回滚） | 改表后在真实 MySQL 上验证 |
| `run-verify.ps1` | Windows 一键验证：新建 `study_plan_verify` 库 → schema → catalog → seed → verify，输出到 `verify-output.txt` | 不动正式库 |

> **2026-10-16 修订**：移除 schema 开头的删库 / 建库；`user.phone` 放宽到 20 位（注销墓碑值）；补外键 `fk_wq_file`、`fk_wq_merged`；

> **2026-10-18 修订**：科目、知识点、公共题库从 `seed.sql` 拆到 `catalog.sql`（id 不变），不导入演示数据的部署也有题可做；`seed.sql` 只留演示数据，须在 `catalog.sql` 之后执行。
> `wrong_category.chapter` 改为非空默认"未分类"；`answer_record` 加唯一键 `uk_ar_batch_q`；seed 修复插入顺序（原版会报 1452 中断）。
> 修订前版本备份在 `_archive/sql-before-step2-2026-10-16/`。冲刺核心表 ER 图见 `docs/diagrams/exports/12-ER图-冲刺核心表.png`。

**演示账号**（密码统一 `Test1234`，哈希已用 jBCrypt 校验通过）

| 手机号 | 角色 | 建好数据后能看到什么 |
|---|---|---|
| 13800000001 | 学生 | 4 条错题（含 1 条待确认的拍照错题）、1 份周计划 + 3 个任务 + 1 次打卡、1 条 AI 答疑、1 份**已提交**作业（其中 1 道主观题待老师批阅） |
| 13900000002 | 教师 | 八年级 3 班（邀请码 `AB12CD`）、1 道自建题目（待审核）、1 份已分层发布的作业、**1 条待批阅的主观题作答**、班级学情报告、家校群消息 |
| 13700000003 | 家长 | 已绑定学生（母亲）、学情周报（含教师评语）、2 条学习提醒、与教师的私聊消息 |
| 13600000004 | 管理员 | 后台管理：概览、用户启用 / 禁用、**1 道待审题**（题 8）、知识点维护、公告群发、内容审核、AI 配置只读 |

## 二、用研构从 SQL 反推 ER 图（实验三的 ER 图）

1. 打开研构的 **ER 图生成** → 左侧「01 导入 SQL」→ 切到 **SQL 导入** 页签
2. 把 `sql/schema.sql` **全文**粘进去（或上传文件）
3. 点「体验测试 SQL」确认解析成功 → 点 **AI 优化 SQL**（可选，能补全关系名）
4. 生成设置里选 **总图型 + 属性型**、勾上 **自动识别外键主键**（外键已在 SQL 里显式声明）
5. 点「生成 ER 图」→ 检查：
   - 应出现 **30 个实体**、**59 条关系线**
   - 核心实体 `user`、`question`、`wrong_question`、`paper` 应是连线最多的几个
   - `subject` 只连到知识点 / 题目 / 班级 / 教师学科，是**基础字典表**，连线少属正常
6. 「导出」→ 选 **Drawio**，得到 `.drawio` 后：
   - 用 draw.io 打开做排版微调（配色可参考 `docs/diagrams/README-drawio使用说明.md` 第八节的参数速查）
   - 导出 PNG + SVG 放进 `docs/diagrams/exports/`，建议命名 `12-ER图.png` / `12-ER图.drawio`
     （`09`~`11` 已被实验二报告的 3 张上传顺序图占用，ER 图请从 `12` 开始编号）

> ⚠️ 研构生成 ER 图会消耗金币（界面显示约 5 金币/次）。**先本地跑一遍 `node tools/check-sql.js` 再导入**，免得解析失败白花金币。

## 三、导入本地 MySQL

> PowerShell 不支持 `<` 重定向，下面的命令请在 **cmd**（命令提示符）里执行，或在 PowerShell 前面加 `cmd /c "..."`。

### 方式 A：命令行（推荐）
```bat
cd /d C:\ai-error-collection-and-personalized-study-plan-system
mysql -u root -p < sql\create-database.sql
mysql -u root -p --default-character-set=utf8mb4 study_plan < sql\schema.sql
mysql -u root -p --default-character-set=utf8mb4 study_plan < sql\catalog.sql
mysql -u root -p --default-character-set=utf8mb4 study_plan < sql\seed.sql
```

### 方式 B：MySQL Workbench（图形界面）
1. 新建 Schema，名字填 `study_plan`，字符集 `utf8mb4`
2. 右键该 Schema → **Set as Default Schema**
3. 依次打开并执行 `schema.sql`、`catalog.sql`、`seed.sql`（都不含 `USE`，会进入默认 Schema）

### 方式 C：一键验证（不动正式库）
```powershell
powershell -ExecutionPolicy Bypass -File .\sql\run-verify.ps1
```
结果写入 `sql\verify-output.txt`，最后一张表逐项列出 PASS / FAIL。

**导入后自检**（期望 30 / 31 / 4）
```sql
SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'study_plan';
SELECT COUNT(*) FROM question;
SELECT COUNT(*) FROM wrong_question;
```

## 四、表的分批执行建议

不必一次建全 30 张。`schema.sql` 末尾注释里分了 3 批：

| 批次 | 张数 | 支持的功能 |
|---|---|---|
| 批 1 | 12 + `clazz` | 注册登录 + 做题判分 + 错题整理 + 拍照录题（**冲刺最小集**；`question` / `paper` 外键引用 `clazz`，需一并建） |
| 批 2 | 8 | 班级管理 + 分组作业 + 家长绑定 + 题目审核 |
| 批 3 | 10 | 学习方案 + 打卡 + 学情报告 + 答疑 + 通讯 + 通知 + 验证码 |

## 五、30 张表全景（按模块）

| 模块 | 表 | 支撑用例 |
|---|---|---|
| 账号权限 | `user` `student_profile` `family_binding` `user_visibility` `teacher_subject` | UC-C-01~04、UC-C-07、UC-S-01、UC-T-01、UC-P-01/02/09 |
| 班级 | `clazz` `class_join_request` `class_member` | UC-S-11、UC-T-02 |
| 题库 | `subject` `knowledge_point` `question` `question_kp` `question_audit` `file_record` | UC-S-02、UC-T-06/09/10 |
| 错题学情 | `wrong_question` `wrong_category` `report` | UC-S-04/05/06/07/08/14、UC-T-03/04/05/13、UC-P-04/05 |
| 学习方案 | `study_plan` `plan_task` `plan_checkin` | UC-S-09/10、UC-P-06 |
| 做题作业 | `paper` `paper_question` `paper_student` `answer_record` | UC-S-02/03/12、UC-T-06/07/08 |
| AI 与通讯 | `qa_record` `session` `session_member` `message` `notification` | UC-S-13、UC-C-05/06、UC-T-11/12、UC-P-03/07/08/10 |
| 辅助 | `sms_code` | UC-C-01/03 |

> ⚠ **用例编号以 `docs/01-系统总体框架与三端用例.md` 为唯一权威源**（与已交付的 `docs/diagrams/01-总体用例图.drawio`
> 逐条一致）。本表原先沿用了一套错位的家长端编号（P-03~P-09 整体位移），已于本次对齐修正。
>
> 全量"用例 → 表"对照可运行 `node tools/check-coverage.js`（当前 **51/51** 条用例全覆盖：公共 8 + 学生 14 + 教师 13 + 家长 10 + 管理员 6）。

## 六、设计约定（后续改表时请沿用）

| 约定 | 说明 |
|---|---|
| 主键 | `BIGINT UNSIGNED AUTO_INCREMENT`，字段名 `id` |
| 时间 | `DATETIME`，统一 `create_time` / `update_time`（后者带 `ON UPDATE CURRENT_TIMESTAMP`） |
| 逻辑删除 | `deleted_at`（NULL = 未删除）。错题删除后保留 30 天可恢复 |
| 状态字段 | 用 `TINYINT` 或短 `VARCHAR` 枚举值，**注释里写清取值**，不建枚举表 |
| 外键 | 全部显式声明（`CONSTRAINT ... FOREIGN KEY`），否则 ER 工具识别不出关系 |
| 字符集 | `utf8mb4`；表的排序规则实际是 `utf8mb4_0900_ai_ci`：`schema.sql` 每张表只写 `DEFAULT CHARSET=utf8mb4`，MySQL 8 取该字符集的默认排序规则，不继承 `create-database.sql` 里库级的 `utf8mb4_general_ci`。两者都不区分大小写 |
| 冗余缓存字段 | `wrong_count` `member_count` `submit_count` `cnt` `mastery` 等由应用层维护，**写操作后必须同步重算**，否则与明细漂移 |
| 建表顺序 | 外键依赖要求被引用表先建：`subject` → `knowledge_point` → `user` → `clazz`/`question` → 其余 |

## 七、自检脚本（改完 SQL 必跑）

四个脚本都不需要连数据库：

```powershell
node tools\check-sql.js        # 结构：表/列唯一性、59 条外键引用的表与列是否存在、反引号配对、INSERT 列数
node tools\check-seed.js       # 一致性：注释自计数、外键取值、作业得分三方对齐、缓存字段、通知 biz_id
node tools\check-coverage.js   # 覆盖度：51 条用例 → 30 张表，找出没表支撑的用例
node tools\check-uc-ids.js     # 编号：docs/01 ↔ 总体用例图 ↔ check-coverage 的 UC 编号是否一致
```

`check-seed.js` 检查的不变量（都是"看起来没问题、实际算不平"的那类错误）：

| # | 检查项 | 典型能抓到什么 |
|---|---|---|
| 1 | schema 注释自计数 | 结尾写"共 29 张"但实际 30 张；"批 3 共 9 张"但列了 10 张 |
| 2 | seed 的外键取值 | 插了 `question_id=9` 但题目只插了 8 条 |
| 3 | 作业三方对齐 | 配了 4 道题却只写 3 条作答、得分却按 4 题算；`submit_status=已提交`但少作答 |
| 4 | 统计表与明细 | `wrong_category.cnt=2` 但明细只有 1 条 |
| 5 | 缓存字段与业务上限 | `member_count` 与实际人数不符；家长绑定数超过 3、孩子数超过 5 |
| 6 | 通知 `biz_id` 指向 | 指向不存在的行；**文案写"还剩 2 道"但对应任务实际还剩 5 道** |

> ⚠️ 脚本能查"算不平"，查不出"语义是否合理"。例如某条错题的错因标签写错、某个状态值选得不合适，
> 仍需人工复核。每次改 seed 后建议顺手看一眼 diff。

## 八、已知取舍与设计边界

| 事项 | 结论 | 理由 |
|---|---|---|
| 登录失败计数（UC-C-02 业务规则写"按**手机号 + IP** 维度"） | **账号级锁定落 MySQL**（`user.fail_count` / `locked_until`，5 次锁 15 分钟）；**IP 维度限流放 Redis**（key 形如 `login:fail:{phone}:{ip}`），不单独建表 | `docs/01` 2.3 节四层架构的数据层已包含 `Redis(缓存/会话)`，短时限流属于缓存职责；落库反而要频繁写表。<br>**若后端最终不用 Redis**：需要新增一张 `login_attempt`（`phone` `ip` `result` `create_time`）来支撑这个维度，届时补上 |
| `wrong_category` / `member_count` / `submit_count` / `cnt` / `mastery` | 保留为**缓存/聚合字段**，由应用层在写操作后同步重算 | 弱项分析与列表页需要快速读取；代价是必须保证一致性，已在 `check-seed.js` 里加了对齐校验 |
| 主观题批阅（`grade_status=1` 待批阅） | **表结构已支持**（`answer_record.grade_status/graded_at/grader_id`）；`seed.sql` 里已补一道 `SUBJECTIVE` 演示题（`question.id=101`，并入 `paper#1`），其作答只置 `grade_status=1`、`is_correct`/`score` 为 NULL | 主观题判分规则仍待老师最终确认（见 `docs/03` 第六节）。**课程内定的做法**：不做生成式 / 自动判分 —— 学生提交后置 `grade_status=1` 并展示参考答案，由教师人工写 `score` / `grade_status=2` / `graded_at` / `grader_id`。若老师最终给出别的规则，只改这一处约定，**表结构不用动**；`tools/check-seed.js` 已加校验，防止主观题被自动判分 |
| `subject` 表没有独立用例 | 保留 | 它是基础字典表，被知识点 / 题目 / 班级 / 教师学科隐式引用；ER 图里显示为"孤立实体"属正常 |

## 九、下一步

- [x] 建表 SQL + 演示数据（本目录）
- [x] 三端用例 → 表 覆盖度核对（0 缺口）
- [x] 三方一致性核对：schema / seed / README / 两份需求文档（`check-seed.js` 全绿）
- [x] 冲刺核心表 ER 图：`docs/diagrams/exports/12-ER图-冲刺核心表.png`（Mermaid 源文件在 `docs/diagrams/`）
- [x] 在真实 MySQL 上跑 `run-verify.ps1`，全部 PASS（2026-10-16：84 项全 PASS，见 `sql/verify-output.txt`）
- [ ] 原型设计（实验三另一半）：首页、拍题页、错题本、学情页、组卷页、绑定页
- [ ] 后端实体类与 Mapper（等后端框架确认后生成）
