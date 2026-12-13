# AI 智能错题整理与个性化学习方案生成系统

> **2026-11-02 工程更新**：最新实现与验收边界见 [工程收尾记录](docs/06-工程收尾与验收记录.md)。旧数据库先运行 [增量迁移](sql/migrations/README.md)；真实模型配置见 [AI 接入说明](backend/AI-INTEGRATION.md)。下文早期进度表和测试数字保留作历史参考。

> xxx大学 · xxx学院 · 软件工程课程实验项目
> 团队：**栀**（胡鹏飞、向秦瑞、李熊静）　班级：4　任课老师：向尧

面向中小学（K12）**学生 / 家长 / 教师**三方的课后学习辅助平台：
学生拍照即录错题 → AI 识别分类 → 诊断薄弱知识点 → 生成个性化学习方案与巩固练习 → 教师看班级学情并分层布置 → 家长看学情周报并监督执行。

---

## 一、先看哪里

| 想做什么 | 打开 |
|---|---|
| **知道还差什么、下一步做什么** | **`docs/04-实验待办清单.md`**（老师任务书 → 现状 → 缺口对照 + P0/P1/P2 待办） |
| `docs/05-团队分工与协作规范.md` | 分工、里程碑、标签与协作规范 | 团队协作 |
| 一分钟了解系统全貌 | `docs/01-系统总体框架与三端用例.md` |
| 看 12 张实验图（一页滚动） | **`docs/图集预览.html`**（双击用浏览器打开） |
| 要图放进报告 | `docs/diagrams/exports/`（PNG 2 倍 + SVG） |
| 要改图 | `docs/diagrams/*.drawio`（用 draw.io 打开，见使用说明）**注：09~11 只有 JPG，无源文件** |
| 建数据库 / 生成 ER 图 | **`sql/README.md`**（用 `schema.sql` 导入，或喂给研构反推 ER 图） |
| 启动后端 / 跑测试 / 看接口文档 | **`backend/README.md`** |
| 启动前端 / 演示流程 | **`frontend/README.md`** |
| 技术选型依据 | `docs/02-决策记录与后端选型.md`（后端已按 A 方案 Spring Boot 实现） |
| 做实验七测试用例 | `docs/03-用例规约明细.md` 第五节（等价类 / 边界值表） |
| 文档总索引 | `docs/README.md` |
## 二、项目结构

```
├── README.md                        ← 本文件
├── .gitignore                       ← 已备好：忽略报告中间产物 / 备份 / 依赖（实验四 git init 后即生效）
├── docs/
│   ├── README.md                    ← 文档与图索引 + 常用命令
│   ├── 01-系统总体框架与三端用例.md      ← 需求基线 + **UC 编号唯一权威源**（实验一~八都引用它）
│   ├── 02-决策记录与后端选型.md         ← 9 条决策（D1~D9）+ 技术栈对比 + 30 张表清单
│   ├── 03-用例规约明细.md              ← P0 用例规约（含异常流）+ 测试素材
│   ├── 04-实验待办清单.md              ← 任务书验收对照 + P0/P1/P2 待办 + 关键路径排期
│   ├── 图集预览.html                  ← 12 张图一页看全（9 张正式 + 3 张报告用上传图）
│   ├── diagrams/
│   │   ├── 00~08-*.drawio           ← 正式图源文件（9 个，人工精修版）
│   │   ├── exports/                 ← 成品：PNG（2 倍）+ SVG 共 18 个，另 09~11 为上传图 JPG
│   │   ├── _reference/              ← 人工精修版源文件（正式图取自这里）
│   │   ├── _script-generated/       ← 历史产物（脚本生成版，不参与交付）
│   │   └── README-drawio使用说明.md  ← 打开 / 改图 / 导出 / 参数速查
│   └── reports/                     ← 实验二报告：已填写 .doc + 报告正文 .md
├── tools/
│   ├── export-images.ps1            ← 正式图 → PNG + SVG
│   ├── export-reference.ps1         ← 参考版 → 图片
│   ├── check-drawio.js              ← 图自检：XML 合法性 / 越界 / 重叠 / 断头线
│   ├── check-sql.js                 ← SQL 结构审查：外键引用 / 列名 / INSERT 列数
│   ├── check-seed.js                ← SQL 一致性审查：注释计数 / 得分对齐 / 缓存字段 / biz_id
│   ├── check-coverage.js            ← 用例 → 表 覆盖度核对（51 条用例 / 30 张表）
│   ├── check-uc-ids.js              ← UC 编号一致性（docs/01 ↔ 总体用例图 ↔ check-coverage）
│   ├── check-entity-schema.js       ← 后端实体 ↔ schema.sql 表名/字段一致性（30 张表）
│   ├── use-reference-diagrams.js    ← 用参考版覆盖正式图
│   ├── _prep-report-assets.js       ← 报告配图素材收集（_temp/report/img/figN）
│   ├── _report-*.ps1                ← 报告流水线：dump / 填充 / 缩放 / 校验（Word COM）
│   ├── _deliver-report.js           ← 报告交付：备份 → 写桌面 → 存档 → 生成 Markdown
│   └── drawio-legacy/               ← 归档：早期代码生成图的脚本
├── docker-compose.yml               ← 一键部署：MySQL + 后端 + nginx 前端（见下文「部署」）
├── .env.example                     ← 部署用环境变量模板（复制为 .env 填写，.env 不提交）
├── docker-compose.prod.yml          ← 云服务器叠加文件（不构建、HTTPS、证书目录）
├── deploy/RUNBOOK.md                ← **云服务器部署手册**：从空 VPS 到 HTTPS 上线、备份、更新与回滚
├── deploy/build-images.sh           ← 本机打包带日期标签的镜像与配置，上传到服务器
├── deploy/mysql/03-demo-seed.sh     ← 数据库首次初始化时按开关导入演示数据
├── deploy/backup.sh                 ← 部署后备份数据库与上传图片（还原方法见下文「部署」）
├── frontend/                        ← Vue 3 前端（学生 / 家长手机页 + 教师控制台 + 管理员后台），说明见 frontend/README.md；Dockerfile + nginx/（站点配置与启动脚本：HTTPS、站点访问密码、安全头）
├── backend/                         ← Spring Boot 3 后端（165 个接口），说明见 backend/README.md；Dockerfile
│   ├── run-local.ps1                ← 本地启动（询问 MySQL 密码，不落盘）
│   ├── run-tests.ps1                ← 跑全部测试（用独立的 study_plan_test 库）
│   └── src/                         ← main：controller / service / mapper / entity；test：接口级集成测试
├── sql/
│   ├── schema.sql                   ← 30 张表建表语句（实验三交付物 / 研构反推 ER 图用）
│   ├── catalog.sql                  ← 基础数据：科目、知识点、公共题库（任何部署都导入）
│   ├── seed.sql                     ← 演示数据（三端登录即有数据可看；在 catalog.sql 之后）
│   └── README.md                    ← 导入方式 + ER 图生成指引 + 表全景
├── _archive/                        ← 历史版本与被替换的文件（含一次备份事故的记录）
└── _temp/
    ├── requirements/                ← 两份原始材料的文本提取（任务书 + 可行性报告）
    └── report/                      ← 实验二报告流水线中间产物（content.txt / filled.doc / img）
```

## 三、实验进度

| 实验 | 主题 | 状态 | 产出物位置 |
|---|---|---|---|
| 实验一 | 项目启动与需求分析 | ✅ 已交付 | 5 张图 `diagrams/exports/00~04`、需求基线 `docs/01` |
| 实验二 | 软件设计基础（类图 / 顺序图） | ✅ 已交付 | 类图 + 6 张顺序图 `diagrams/exports/05~11`；**报告** `docs/reports/`（.doc 已填写 + 正文 .md） |
| 实验三 | 原型设计 + 数据库设计 | 🟡 建表 SQL 30 张 + 演示数据已完成（用例覆盖 51/51），ER 图 / 原型待做 | `sql/schema.sql`、`sql/seed.sql`；ER 图用研构反推见 `sql/README.md` |
| 实验四 | Git 与团队协作 | ⏳ 未开始 | 计划：按用例编号建 Issue |
| 实验五~六 | 敏捷冲刺（编码） | ✅ 后端三轮 + 题库、消息中心、家长绑定、班级学情、错题重做、账号与隐私、家校沟通、AI 答疑、成绩 / 错题打印 / 成长档案、家长方案监督、Docker Compose 部署、师生通讯 / 消息确认 / 教学数据导出（288 个测试通过）+ 前端演示闭环（登录 → 录题 → 错题本 → 练习 → 弱项 / 方案 / 打卡 → 组卷布置 → 提交批阅 → 家长查看） | `backend/`：三端登录、做题判分、错题整理、拍照录题（Mock OCR）、弱项分析 / 学习方案 / 打卡、家长只读查看学情、**教师主线：班级管理 → 智能组卷 → 分层布置 → 批改讲评**；用例清单见 `backend/README.md` 第一节 |
| 实验七 | 软件测试 | ⏳ 未开始 | 测试素材已备好：`docs/03` 第五节 |
| 实验八 | 部署、评审、复盘 | ⏳ 未开始 | 架构见 `docs/01` 第 2.3 节 |

## 四、图一览（9 张正式 + 3 张报告用上传图）

| 编号 | 图 | 实验 |
|---|---|---|
| 00 | 模块 × 角色权限矩阵 | 一 |
| 01 | 总体用例图（**全部 51 条 UC 编号的权威出处**） | 一 |
| 02 | 学生端用例图 | 一 |
| 03 | 教师端用例图 | 一 |
| 04 | 家长端用例图 | 一 |
| 05 | 类图（23 个类） | 二 |
| 06 | 顺序图 · 拍照录题 | 二 |
| 07 | 顺序图 · 智能组卷与分层布置作业 | 二 |
| 08 | 顺序图 · 注册 / 登录 | 二 / 七 |
| 09~11 | 顺序图 · 学情周报与家校协同 / 学生登录与成绩查询 / 教师端班级管理 | 二（上传图，**带 ProcessOn 水印、无源文件**） |

## 五、技术栈（方向）

| 层 | 选型 |
|---|---|
| 前端 | Vue 3 + Vite + Vue Router + Pinia；学生 / 家长端 Vant，教师端 Element Plus（按 `/student` `/parent` `/teacher` 路由分区），见 `frontend/README.md` |
| 后端 | Java 17 + Spring Boot 3.5 + MyBatis-Plus 3.5 + JWT（jjwt）+ springdoc（Swagger），见 `backend/README.md` |
| 数据库 | MySQL 8（本地开发用本机 MySQL；部署用 docker compose 里的 MySQL 8.4，上云阶段改连接串即可） |
| AI / OCR | 预留接口 + 本地 Mock，实验八前接真实 API |
| AI 与部署 | 前端 Vercel / 后端 Railway 或阿里云高校计划（实验八） |

## 六、部署（Docker Compose）

一条命令起三个容器：MySQL 8.4（`db`）+ 后端（`app`，prod 配置）+ nginx 托管前端并把 `/api` 转发给后端（`web`，唯一对外端口）。前端与接口同源，不需要跨域配置。

```bash
cp .env.example .env        # 填 MYSQL_ROOT_PASSWORD、DB_PASSWORD、JWT_SECRET（openssl rand -base64 48）
docker compose up -d --build
docker compose ps           # 三个服务都是 healthy / running 后
```

浏览器打开 http://localhost:8000（端口改 `.env` 的 `WEB_PORT`），用演示账号 `13800000001` / `Test1234` 登录。

- **数据**：MySQL 数据目录与错题图片分别在命名卷 `mysql-data`、`uploads` 里，`docker compose down` 不会丢；`down -v` 会连同数据一起删除。
- **建表、基础数据与演示数据**：只在数据卷第一次初始化时按文件名顺序执行——`sql/schema.sql`（01）→ `sql/catalog.sql`（02，科目 / 知识点 / 公共题库，总会导入）→ `deploy/mysql/03-demo-seed.sh`（03，`LOAD_DEMO_DATA=true` 时导入 `sql/seed.sql`）。不要演示数据时把 `LOAD_DEMO_DATA` 改为 `false`，并在 `.env` 设 `BOOTSTRAP_PHONE` / `BOOTSTRAP_PASSWORD`：库里没有任何用户时，后端启动即创建这个首个账号（默认老师），之后学生、家长自行注册；数据卷已存在时改开关不会补导。
- **验证码**：prod 默认不在接口里返回验证码，Mock 短信只打印到日志：`docker compose logs app | grep Mock`；演示服务器可设 `SMS_EXPOSE_CODE=true`，注册页自动填入（仅限演示）。
- **接口文档**：默认关闭；演示时在 `.env` 设 `SWAGGER_ENABLED=true`，`docker compose up -d app` 后访问 http://localhost:8000/swagger-ui.html。
- **健康检查**：`GET /api/health`（免登录，数据库可用才 200），compose 用它判断后端就绪，nginx 等后端就绪后才启动。
- **时区**：`app`、`db` 容器都设 `TZ=Asia/Shanghai`；后端连库另外固定会话时区 +08:00，业务时钟固定 Asia/Shanghai。
- **状态**：已在 Windows 11 + Docker Desktop 4.95.0（引擎 29.8.2，WSL2，compose v5.6.0）、MySQL 8.4.11，2026-10-18 上按上面的步骤验收通过（含 `down` / `up -d` 后数据与图片保留），详见 `backend/README.md` 第七节假设 96。

**备份与还原**（栈运行中，在仓库根目录执行；备份文件含数据库内容，`backups/` 已在 .gitignore 中）：

```bash
./deploy/backup.sh            # 生成 backups/study_plan-时间.sql.gz 与 uploads-时间.tar.gz，每类保留最近 14 份
```

```bash
gzip -dc backups/study_plan-20261018-030000.sql.gz | docker compose exec -T db sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'
```

```bash
docker compose exec -T app sh -c 'rm -rf /data/uploads/* && tar -C /data -xzf -' < backups/uploads-20261018-030000.tar.gz
```

云服务器上可用 crontab 每天跑一次备份（脚本开头有示例）。Windows 的 Git Bash 里同样可用。

- **其他运维设置**：容器日志按 10MB × 5 份轮转；后端容器内存上限默认 768MB（`.env` 的 `APP_MEM_LIMIT`，JVM 堆约为其 75%）；nginx 隐藏版本号并加 `X-Content-Type-Options`、`X-Frame-Options`、`Referrer-Policy` 响应头（`frontend/security-headers.conf`）。
- **演示原图**：`sql/seed.sql` 里两张错题原图随后端打包（`backend/src/main/resources/demo-uploads/`），启动时若有记录指向它们而上传目录里没有，就自动复制过去，已有的文件不覆盖。
- **上云**：按 `deploy/RUNBOOK.md` 从空的 Ubuntu / Debian 云主机一路复制命令到 HTTPS 上线（SSH 只用密钥、防火墙、交换空间、Docker 开机自启、Let's Encrypt 证书与自动续期、站点访问密码、每日备份与拉回本机、带日期标签的镜像更新与回滚）。已在本机按手册完整演练：从镜像包载入、HTTPS 与跳转、站点访问密码与接口 cookie、无演示数据 + 首个账号、回滚。

## 团队成员

- 胡鹏飞：202531116020229
- 费涵：202531116020131
- 向秦瑞：202531116020170
- 李熊静：202531116020196（软件工程2504班，负责打杂）
