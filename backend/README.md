# 后端（Spring Boot 3）

Java 17 + Spring Boot 3.5 + MyBatis-Plus 3.5 + MySQL，鉴权用 JWT，接口文档用 springdoc（Swagger UI）。
选型依据见 `docs/02-决策记录与后端选型.md`（A 方案）。

## 一、已实现的用例（91 个接口）

| 用例 | 接口前缀 | 说明 |
|---|---|---|
| UC-C-01~03 注册 / 登录 / 忘记密码（三端共用） | `/api/auth` | 密码登录、验证码登录、注册、重置；登录后按角色返回首页路由 |
| UC-S-01 学生档案 | `/api/student/profile` | 年级首次做题前必填 |
| UC-S-02 做题与自动判分 | `/api/student/practice` | 抽题 → 提交 → 判分 → 答错自动进错题本 |
| UC-S-04 错题整理 | `/api/student/wrong-questions` | 列表筛选、详情、统计、错因、改知识点、删除 / 恢复、合并 |
| UC-S-05 拍照录题（Mock OCR） | `/api/student/photo-entries`、`/api/files` | 上传 → 识别 → 核对 → 确认入错题本；图片仅本人可读 |
| **UC-S-08 弱项分析** | `/api/student/analysis`、`/api/student/reports` | 按知识点算掌握度（错题次数 + 作答正确率 + 时间衰减），输出弱项 TOP N；报告存档；每周一 08:00 自动生成上周周报并通知家长 |
| **UC-S-09 个性化学习方案** | `/api/student/plans` | 按弱项生成 7 天任务 → 预览 → 微调 → 保存；替换 / 放弃；按天推送提醒 |
| **UC-S-10 执行计划与打卡** | `/api/student/plan-tasks` | 打卡、进度统计、按任务一键开始练习、方案调整申请 |
| **UC-P-04 / 05 / 06 家长查看学情（只读）** | `/api/parent/children/{id}/...` | 孩子的方案与完成情况、弱项分析、学情报告、错题本；受绑定关系与孩子设置的可见范围约束 |
| **UC-T-02 班级管理** | `/api/teacher/classes` | 创建班级（名称 1~20 字、6 位邀请码）、重置邀请码、成员名单、移除成员（二次确认，学习数据保留）、通过 / 拒绝加入申请、班级弱项 |
| **UC-S-11 加入班级** | `/api/student/classes` | 凭邀请码申请、等待教师确认；重复申请幂等；我的班级 |
| **UC-T-06 智能组卷** | `/api/teacher/papers` | 按知识点 / 难度分布（和 = 100%）/ 题量（1~50）抽题生成草稿；班级题优先；覆盖率 ≥80%；题目不足三选项；超时返回部分；换题、增删题、改标题（版本号防并发）；复制为新草稿 |
| **UC-T-07 分层布置作业** | `/api/teacher/papers/{id}/publish`、`/withdraw`、`/layer-suggestion` | 基础 / 提升 / 挑战分层（手动或按学情建议）、截止时间精确到分钟、空层需确认、重复发布幂等、撤回（二次确认，作答保留）与撤回重发；通知学生与家长 |
| **UC-S-12 我的作业** | `/api/student/assignments` | 作业列表、作答、提交（只能一次）、查看批改结果 |
| **UC-T-08 作业批改与讲评** | `/api/teacher/papers/{id}/submissions`、`/grading`、`/review`、`/api/teacher/answers/{id}/grade` | 提交情况、主观题批阅队列与给分、讲评清单 |
| **UC-T-09 / 10 班级题库与上传题目** | `/api/teacher/classes/{id}/questions` | 本班自建题的录入 / 修改 / 删除（逻辑删除），必填校验，选择题答案规范为字母；题干重复先 409 `DUPLICATE_STEM` 再确认；已组卷的题不能改题干与答案；CSV 批量导入（≤1000 行、UTF-8 / GBK，任一行不合格整批不导入并返回行号，重复行 409 确认）；新题记一条待审核（管理员审核为 P2，题目照常可用） |
| **UC-C-05 消息中心** | `/api/notifications` | 三端共用：列表（按类型 / 只看未读）、未读数、标为已读、全部已读；计划提醒到点后才显示；学生申请加入班级时通知教师，通过 / 拒绝时通知学生 |
| **UC-P-02 绑定 / 解绑学生账号** | `/api/parent/bindings`、`/api/student/bindings` | 家长凭孩子手机号或学号发起 → 孩子 24 小时内确认 / 拒绝 → 任一方解绑（二次确认）；1 名学生最多 3 位家长、1 位家长最多 5 个孩子；重复申请幂等；双方都收到 `BIND` 通知 |
| 家长首页 | `/api/parent/children` | 已绑定的孩子 |
| 字典 | `/api/catalog` | 科目、知识点 |

数据层：30 张表全部有实体类与 Mapper（`EntityMappingTest` 逐列核对实体与真实表结构一致）。
完整接口与字段说明：启动后打开 **http://localhost:8080/swagger-ui.html**（右上角 Authorize 填登录返回的 token）。

## 二、本地运行

**准备**：JDK 17、本机 MySQL（已按 `sql/README.md` 建好 `study_plan` 库并导入 schema + seed）。不需要单独安装 Maven，`mvnw.cmd` 首次运行会自动下载。

```powershell
cd backend
powershell -ExecutionPolicy Bypass -File .\run-local.ps1
```

- 会询问 MySQL 密码（输入不显示、不写入任何文件）。
- 演示账号：学生 `13800000001` / 教师 `13900000002` / 家长 `13700000003`，密码均为 `Test1234`。
- 开发模式下验证码在 `/api/auth/sms-code` 的响应 `devCode` 字段里返回（代替短信），同时打印到控制台。
- JWT 密钥每次启动随机生成，重启后需要重新登录。

## 三、跑测试

```powershell
cd backend
powershell -ExecutionPolicy Bypass -File .\run-tests.ps1                  # 全部（约 50 秒）
powershell -ExecutionPolicy Bypass -File .\run-tests.ps1 -Test PlanApiTest       # 只跑一个类
```

- 测试连本机 MySQL 的 **`study_plan_test`** 库（不存在会自动创建），用仓库里的 `sql/schema.sql` + `seed.sql` 建库，每个测试前重置数据；**不会动 `study_plan`**。
- 当前 207 个测试，覆盖上面各用例的主流程、`docs/03-用例规约明细.md` 中的异常流与边界值，以及安全测试 S1、S2、S4~S10。实验七可直接引用测试名作为用例。

| 测试类 | 覆盖 |
|---|---|
| `AuthApiTest`、`SecurityApiTest` | UC-C-01~03、S1、S8~S10 |
| `PracticeApiTest`、`GradingServiceTest` | UC-S-02 判分规则与异常流 |
| `WrongBookApiTest` | UC-S-04、S7 |
| `PhotoEntryApiTest` | UC-S-05、S5 |
| `AnalysisApiTest` | UC-S-08 掌握度公式、时间衰减、周期、周报 |
| `PlanApiTest` | UC-S-09 / 10：弱项 6/7/8 个、时长 9/10/120/121、连续 3 天规则、替换方案、打卡完成度 |
| `ParentChildApiTest` | UC-P-04~06、S2、S4、可见范围 |
| `FamilyBindingApiTest` | UC-P-02：手机号 / 学号发起、未注册与非学生账号、学生绑定 2/3/4 位家长、家长绑定 4/5/6 个孩子（发起与确认都校验）、24 小时边界 23:59/24:00/24:01、拒绝后重申请、重复申请幂等、双方解绑后立即失去访问、他人的绑定 403、家长不能替孩子确认或调学生写接口（E8） |
| `ClassApiTest` | UC-T-02 / UC-S-11：班级名 0/20/21 字、邀请码正确 / 错误 / 大小写、重复加入、移除后数据保留、S6 |
| `PaperApiTest` | UC-T-06：题量 0/1/50/51、难度分布 99/100/101%、题目不足三选项、班级题优先、覆盖率 80%、超时、并发编辑、已发布不可改、S6 |
| `AssignmentApiTest` | UC-T-07 / UC-S-12 / UC-T-08：截止时间 = 当前 / 早 1 分钟、空班级、空层确认、重复发布、撤回与重发、主观题待批阅与批阅、讲评清单 |
| `QuestionBankApiTest` | UC-T-09 / 10：必填与答案格式、重复题干确认、只有班主任可用（S6）、已组卷限制、班级题只给本班学生练、导入 0 / 1 / 1000 / 1001 行、错误行号、GBK 文件、重复行确认 |
| `NotificationApiTest` | UC-C-05：未到点的提醒不显示、单条 / 全部已读、不能读别人的通知、类型筛选、加入班级的申请与结果通知 |
| `EntityMappingTest`、`ClockConsistencyTest` | 30 张表映射、应用时钟与数据库一致 |

## 四、配置（全部来自环境变量，仓库里没有任何真实密码）

| 变量 | 必填 | 说明 |
|---|---|---|
| `DB_PASSWORD` | 是 | 数据库密码 |
| `JWT_SECRET` | 是 | JWT 签名密钥，至少 32 字节（`run-local.ps1` 会临时生成） |
| `DB_URL` | 否 | 默认本机 `study_plan`；上云时改成云数据库地址，**保留** `connectionTimeZone=%2B08:00&forceConnectionTimeZoneToSession=true` |
| `DB_USERNAME` | 否 | 默认 `root` |
| `UPLOAD_DIR` | 否 | 错题图片目录，默认 `./uploads`（已加入 .gitignore） |
| `CORS_ORIGINS` | 否 | 前端地址，默认 `http://localhost:5173`（Vite 默认端口），多个用逗号分隔 |
| `SMS_EXPOSE_CODE` | 否 | 开发环境 `true`；**生产必须 `false`** |
| `SWAGGER_ENABLED` | 否 | 默认 `true`，上线可关 |

业务参数在 `application.yml` 的 `app.*` 下：弱项阈值 `app.analysis.weak-threshold`（默认 3）、时间衰减半衰期 `half-life-days`（默认 14 天）、方案最多弱项数 `app.plan.max-weak-points`（默认 7）等。

## 五、代码结构（对应实验二类图的三类）

```
src/main/java/com/studyplan/
├── controller/   边界类：只做参数校验与调用 service（AuthController、PracticeController、PlanController ...）
├── service/      控制类：业务规则（GradingService、WrongBookService、AnalysisService、PlanService、ReportService ...）
├── mapper/       数据访问（MyBatis-Plus BaseMapper，少量自定义 SQL 写在注解里）
├── entity/       实体类：与 sql/schema.sql 的 30 张表一一对应
├── dto/          请求 / 响应对象（按模块分文件）
├── ai/           OcrService、AiAnalysisService 接口 + Mock 实现（决策 D8）
├── security/     JWT、登录拦截器、@RequireRole
├── config/       配置（时钟、分页、跨域、Swagger）
└── common/       统一响应、业务异常、全局异常处理
```

## 六、约定与关键规则（前端对接必读）

- **响应格式**：`{"code": "OK", "message": "成功", "data": ...}`。失败时 HTTP 状态码表示类别（400 参数 / 401 未登录或已失效 / 403 无权限 / 409 需确认或冲突 / 429 太频繁），`code` 用于前端分支，`message` 可直接展示。
- **401** → 跳登录页并保留原路由（UC-C-02 E5）。重置密码后旧 token 立即失效。
- **越权与不存在都返回 403**「资源不存在或无权访问」，不泄露资源是否存在（S7）。
- **时间**：全系统按北京时间。业务代码用注入的 `Clock`（`LocalDateTime.now(clock)`），**不要写无参 `LocalDateTime.now()`**：本机就出现过 Windows 时区与 MySQL 时区相差 7 小时的情况。
- **判分规则**（需写在做题页面上）：单选全对得分；多选全对满分、只漏选得一半、有错选 0 分；填空忽略空格、全角半角、英文大小写；主观题给参考答案并标记待批阅；未作答 0 分且不进错题本。
- **做题提交**：前端每次提交生成一个 `batchNo`（如 UUID），断网重试时沿用同一个；重复提交返回首次结果（`duplicate: true`）。
- **题库不足**：开始练习返回 409 `INSUFFICIENT_QUESTIONS`（`data` = 可用题数）→ 弹窗确认 → 带 `allowFewer: true` 重试。
- **错题合并**：题干差异大时返回 409 `MERGE_NEEDS_CONFIRM` → 二次确认 → 带 `confirm: true` 重试。
- **图片**：`/api/files/{id}` 需要带 token，前端用 `fetch` 取 blob 再显示，不能直接放进 `<img src>`。
- **Mock OCR**：按文件名触发不同分支，方便演示和测试：含 `blur` 未识别到文字，含 `timeout` 服务不可用并进重试队列，含 `sample-1`~`sample-4` 固定返回某道预置题（`sample-2` 会提示与演示学生的已有错题重复）。接入真实 OCR 时新增一个 `OcrService` 实现并标 `@Primary`，其余代码不用改。
- **弱项与掌握度**（UC-S-08，弱项分析页可展示公式）：
  - 某知识点累计答错次数 E（含重复答错）≥ 3 即为弱项；
  - 每次错误按"距今天数"衰减，半衰期 14 天，得衰减错误 D；
  - 掌握度 = 0.5 × 周期内该知识点作答正确率 + 0.5 × 3 / (3 + D)，0~1，越低越薄弱，弱项按掌握度从低到高排序。
  - 错题本单条错题的 `mastery` 字段仍是做题时的即时规则（答错减半、答对 +0.3、≥0.8 为已掌握），两者用途不同：前者看知识点、后者看单题。
- **学习方案**（UC-S-09 / 10）：
  - 先 `POST /plans/preview` 预览，学生可增删改任务，再 `POST /plans` 保存（带 `tasks` 即为微调版）。
  - 方案从当天起连续 7 天；最多排 7 个弱项，其余在 `deferredKps` 里提示"排入下周"；每日时长 10~120 分钟，约 3 分钟一题、5 题一个任务、每天最多 4 个任务；同一知识点不连续 3 天；题库没题的知识点自动变成"复习"任务。
  - 已有进行中的方案时保存返回 409 `PLAN_EXISTS` → 确认后带 `replaceExisting: true` 重试，旧方案标记为已放弃。（规约 E4 的"合并"未实现，只支持替换。）
  - 没有弱项时返回 400 `NO_WEAKNESS`，引导去做题。
  - 打卡：日期已到的任务才能打卡，当天重复打卡覆盖当天记录；练习任务累计完成题量达到推荐题量即完成，复习任务打卡即完成；全部完成后方案自动变为已完成。
- **家长**：除绑定 / 解绑外，家长接口都是 GET，孩子的学习数据没有任何写接口（决策 D1）。只能看已绑定（BOUND）的孩子；孩子在 `family_binding.visibility_scope` 或 `user_visibility` 里关闭的部分返回 403 `SCOPE_HIDDEN`。
- **绑定孩子**（UC-P-02）：
  - 家长 `POST /api/parent/bindings`，`account` 为 11 位手机号或学号，`relation` 选填（≤16 字）。未注册 400 `STUDENT_NOT_FOUND`，不是学生账号 400 `NOT_STUDENT`；孩子已有 3 位家长 409 `PARENT_LIMIT`，家长已绑 5 个孩子 409 `CHILD_LIMIT`。已在审核中 / 已绑定时幂等返回 `duplicate: true`，不再发通知。
  - 孩子确认前，家长端只看得到孩子的昵称和打码手机号，真实姓名与年级在绑定后才返回。
  - 申请满 24 小时失效（`expire_at` 当刻起不能确认：23:59 可以，24:00 不行），返回 409 `BIND_EXPIRED`；不跑定时任务，查询列表时把过期的改为 `EXPIRED`。被拒绝、失效、解绑后都可以重新发起（复用原记录，重新计时）。确认时再查一次人数上限。
  - 解绑：`DELETE /api/parent/bindings/{id}` 或 `/api/student/bindings/{id}`，先返回 409 `CONFIRM_REQUIRED`，带 `?confirm=true` 后生效；状态变为 `UNBOUND`，家长立即无法查看，历史通知保留。
  - 通知 `type=BIND`：发起 → 孩子（`BIND_REQUEST`），确认 / 拒绝 → 家长（`BIND_APPROVED` / `BIND_REJECTED`），解绑 → 另一方（`BIND_UNBOUND`）；`bizId` 为绑定记录 id。
- **班级**（UC-T-02 / S-11）：移除成员、撤回作业都要二次确认：先返回 409 `CONFIRM_REQUIRED`，前端确认后带 `?confirm=true` 重试。非本人班级 / 试卷与不存在的一样返回 403（S6）。
- **组卷编辑**（UC-T-06）：换题、增删题、改标题都要带上次拿到的 `version`；返回 409 `VERSION_CONFLICT` 时刷新后再改。题目不足返回 409 `INSUFFICIENT_QUESTIONS`，`data.options` 是可选的补救方式（`LOWER_DIFFICULTY` / `FEWER` / `CROSS_KP`），对应请求里的 `allowLowerDifficulty` / `allowFewer` / `allowCrossKp`。
- **发布作业**（UC-T-07）：`deadline` 传 `yyyy-MM-ddTHH:mm:00`（秒为 0）；有层没选学生时先返回 409 `EMPTY_LAYER_CONFIRM`，确认后带 `confirmEmptyLayers: true`。
- **主观题**：提交后显示参考答案、得分为空、状态"待批阅"；教师批阅后 verdict 变为 `GRADED`，只有分数、不判对错。

## 七、已知限制与后续工作

| 项 | 现状 | 下一步 |
|---|---|---|
| 登录失败计数 | 按账号统计；规约要求"手机号 + IP" | 上云阶段加 Redis 或 login_attempt 表 |
| 账号不存在的提示 | 与密码错误同一提示（防账号枚举，UC-C-02 E2）；与 E1 冲突 | 答辩时说明取舍 |
| 单题掌握度 | 即时规则，无时间衰减；时间衰减只在知识点级分析里做 | 可在错题重做（UC-S-06）时统一 |
| 方案"合并" | 只支持替换已有方案 | 如老师要求再做 |
| 教师端 | 主线已完成（UC-T-02/06/07/08）；班级学情（UC-T-03/04/05）、班级题库与上传审核（UC-T-09/10）、家校沟通（UC-T-12）、数据导出（UC-T-13）未做 | 下一轮可做 UC-T-04 班级学情（已有 `classWeakPoints` 可复用） |
| 主观题判分规则 | 待任课老师确认（docs/03 第六节）；目前只支持教师手动给分，不自动判分 | 老师确认后再定是否需要"参考答案 + 自评" |
| 消息 / 通知中心 | 方案提醒与周报会写入 `notification` 表，但没有查看接口 | UC-C-05 通知列表 / 已读 |
| AI 答疑 | 未做（`qa_record` 实体已就绪） | UC-S-13，需要在 `ai/` 下新增 `QaService` 接口 + Mock |
| 短信 / OCR / AI | 均为 Mock | 实验八接真实服务，改为新实现类即可 |
| 工程化 | 已是 git 仓库（Gitee）；没有 Dockerfile、生产配置、CI | 实验八 |
| Spring Boot 版本 | 3.5 是 3.x 最后一个版本，官方免费支持预计已在 2026 年中结束（以 spring.io 为准） | 课程期内可用；长期维护再升级 4.x |

### 实现中所做的假设（教师主线，2026-10-16）

规约没有写明、又必须定下来才能实现的地方，按下面处理。若与任课老师的理解不同，改动都集中在对应 Service 里。

**UC-T-02 / UC-S-11 班级**
1. 班级名称按去掉首尾空格后的字符数计 1~20 字（中文、英文都按 1 个字计）。
2. 邀请码由 6 位大小写字母 + 数字随机生成，但**校验时不区分大小写**：表的排序规则 `utf8mb4_0900_ai_ci`（不区分大小写）下唯一键本就不区分大小写，两个只差大小写的码不可能同时存在，区分大小写不会更安全，只会让学生输错。
3. `class_member` 只记录已通过的成员（`join_status=1`）；待确认的申请只在 `class_join_request` 里。
4. `class_join_request` 的唯一键是（班级, 学生, 状态）：被移除后重新申请再通过、被拒后再申请再拒绝时，会先删除同状态的旧申请记录再更新。删除的只是申请流水，不是学习数据。
5. 移除成员只删除 `class_member` 记录；该生的错题、作答、已布置的作业（`paper_student`）都保留。
6. 成员名单的"最近活跃"取该生最近一次提交练习或作业的时间。
7. "班级弱项"（组卷一键带入）= 成员各自弱项（UC-S-08 口径）的汇总，按"把它列为弱项的人数"排序，取前 10。

**UC-T-06 智能组卷**
8. 所选知识点必须属于同一科目；选章节时包含其下所有子知识点的题。
9. 题源 = 本班的班级专属题（`source=CLASS` 且 `clazz_id` 为本班）+ 公共题（`PUBLIC`），排除已下架和审核拒绝的题；抽题时优先班级题，并优先选能覆盖尚未覆盖知识点的题。
10. 各难度题数按百分比用最大余数法取整，保证合计等于题量。
11. **知识点覆盖率** = 至少有 1 题落在其下（含子知识点）的所选知识点数 ÷ 所选知识点数。只在生成时校验；生成后的手动换题 / 增删题不再校验（试卷表没有字段保存所选知识点，不改表结构）。
12. E1 三个选项的执行顺序：先降低难度，再跨知识点补充，最后减少题量；跨知识点补充只在同一科目内。
13. E4"返回已抽到的部分"：超时时已抽到的题照常保存为草稿并标记 `partial=true`，此时不校验覆盖率；一题都没抽到则返回 409 让教师重试。
14. 作业卷总分固定 100 分，平均分给每题，余数给前面的题；增删题后重新分配。
15. **E5 并发编辑**：`paper` 表没有版本列，用 `update_time` 当版本号（比较并递增，每次编辑至少 +1 秒，因为 DATETIME 只精确到秒）。不改表结构。
16. **"已发布后不可改（需撤回重发）"**：已发布和已撤回的试卷内容都不能改；撤回后可以把同一份卷再次发布（学生名单幂等）；要改内容就"复制为新草稿"编辑后另行发布。这样已提交作答对应的题目永远不变。

**UC-T-07 分层布置作业**
17. 截止时间必须秒为 0（精确到分钟），且晚于当前时间；等于当前这一分钟也不合法（这一分钟已经开始）。
18. 一份试卷只能发布给它所属的班级；学生只能来自本班已通过的成员。
19. E2"某层未选中任何学生"按基础 / 提升 / 挑战三层逐一判断。
20. 已发布的作业再次发布（追加学生）时沿用原截止时间；撤回后再发布用新的截止时间。
21. 自动分层是建议接口：按该生全部已判分作答的正确率，≥80% 挑战、≥60% 提升、其余（含没有作答记录）基础；教师确认后再发布，`assign_type` 记为 AUTO。
22. 发布时通知学生本人与已绑定（BOUND）的家长（`notification` 类型 HOMEWORK）。
23. `paper.layer`：所有学生同一层时记该层，多层混合时为空（每个学生的层在 `paper_student.layer`）。

**UC-S-12 我的作业**（docs/01 只有一句概述，按最小闭环）
24. 只能看到布置给自己的、已发布或已撤回的作业；草稿不可见。
25. 每份作业只能提交一次；过截止时间或已撤回都不能提交（不做迟交）。
26. 判分与自主练习完全相同，答错的客观题同样进错题本（来源 EXAM），与"答错自动进错题本"的既有约定一致。

**UC-T-08 作业批改与讲评**（docs/01 只有一句概述，按最小闭环）
27. 主观题不自动判分（docs/03 第六节待定）：提交时 `grade_status=1`、`is_correct` 与 `score` 为空并显示参考答案；教师批阅只写 `score`、`grade_status=2`、`graded_at`、`grader_id`，**不写 `is_correct`**；主观题不进错题本。
28. 教师可重新批阅（改分）；`answer_record` 没有评语字段，所以批阅不带评语。
29. 学生作业得分 = 已有分数之和；还有待批阅主观题时提交状态为"已提交"，全部批完为"已批阅"；纯客观题作业提交即"已批阅"。
30. "讲评清单"= 逐题统计：客观题正确率与出现最多的 3 个错误答案，主观题已批阅人数与平均分；按正确率从低到高排序。
