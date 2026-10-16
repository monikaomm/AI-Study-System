# 后端（Spring Boot 3）

Java 17 + Spring Boot 3.5 + MyBatis-Plus 3.5 + MySQL，鉴权用 JWT，接口文档用 springdoc（Swagger UI）。
选型依据见 `docs/02-决策记录与后端选型.md`（A 方案）。

## 一、已实现的用例（46 个接口）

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
| 教师 / 家长首页 | `/api/teacher/classes`、`/api/parent/children` | 我的班级、已绑定的孩子 |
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
powershell -ExecutionPolicy Bypass -File .\run-tests.ps1                  # 全部（约 30 秒）
powershell -ExecutionPolicy Bypass -File .\run-tests.ps1 -Test PlanApiTest       # 只跑一个类
```

- 测试连本机 MySQL 的 **`study_plan_test`** 库（不存在会自动创建），用仓库里的 `sql/schema.sql` + `seed.sql` 建库，每个测试前重置数据；**不会动 `study_plan`**。
- 当前 147 个测试，覆盖上面各用例的主流程、`docs/03-用例规约明细.md` 中的异常流与边界值，以及安全测试 S1、S2、S4、S5、S7~S10。实验七可直接引用测试名作为用例。

| 测试类 | 覆盖 |
|---|---|
| `AuthApiTest`、`SecurityApiTest` | UC-C-01~03、S1、S8~S10 |
| `PracticeApiTest`、`GradingServiceTest` | UC-S-02 判分规则与异常流 |
| `WrongBookApiTest` | UC-S-04、S7 |
| `PhotoEntryApiTest` | UC-S-05、S5 |
| `AnalysisApiTest` | UC-S-08 掌握度公式、时间衰减、周期、周报 |
| `PlanApiTest` | UC-S-09 / 10：弱项 6/7/8 个、时长 9/10/120/121、连续 3 天规则、替换方案、打卡完成度 |
| `ParentChildApiTest` | UC-P-04~06、S2、S4、可见范围 |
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
- **家长**：所有家长接口都是 GET。只能看已绑定（BOUND）的孩子；孩子在 `family_binding.visibility_scope` 或 `user_visibility` 里关闭的部分返回 403 `SCOPE_HIDDEN`。

## 七、已知限制与后续工作

| 项 | 现状 | 下一步 |
|---|---|---|
| 登录失败计数 | 按账号统计；规约要求"手机号 + IP" | 上云阶段加 Redis 或 login_attempt 表 |
| 账号不存在的提示 | 与密码错误同一提示（防账号枚举，UC-C-02 E2）；与 E1 冲突 | 答辩时说明取舍 |
| 单题掌握度 | 即时规则，无时间衰减；时间衰减只在知识点级分析里做 | 可在错题重做（UC-S-06）时统一 |
| 方案"合并" | 只支持替换已有方案 | 如老师要求再做 |
| 教师端 | 只有"我的班级"查询 | 班级管理 → 智能组卷 → 分层布置 → 批阅（UC-T-02/06/07/08），实体已就绪 |
| 家长端写操作 | 绑定 / 解绑 / 审核（UC-P-02）未做 | 实体已就绪 |
| 消息 / 通知中心 | 方案提醒与周报会写入 `notification` 表，但没有查看接口 | UC-C-05 通知列表 / 已读 |
| AI 答疑 | 未做（`qa_record` 实体已就绪） | UC-S-13，需要在 `ai/` 下新增 `QaService` 接口 + Mock |
| 短信 / OCR / AI | 均为 Mock | 实验八接真实服务，改为新实现类即可 |
| 工程化 | 没有 Dockerfile、生产配置、CI，项目还不是 git 仓库 | 实验四 / 八 |
| Spring Boot 版本 | 3.5 是 3.x 最后一个版本，官方免费支持预计已在 2026 年中结束（以 spring.io 为准） | 课程期内可用；长期维护再升级 4.x |
