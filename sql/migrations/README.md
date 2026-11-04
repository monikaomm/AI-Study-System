# 数据库增量升级

全新部署使用 `sql/schema.sql`。已有数据库先备份，然后执行以下命令；不能重新导入会删表的 schema.sql。

```powershell
# DB_PASSWORD 从当前环境读取，密码不会拼入进程参数。
./sql/migrate.ps1 -Database study_plan -MySqlPath 'C:/Program Files/MySQL/MySQL Server 26.7/bin/mysql.exe'
```

脚本按版本顺序执行迁移，并在 `schema_migration` 记录 SHA-256。重复执行会跳过已完成版本，修改历史文件会报错。
MySQL 的建表/改表会自动提交，不能保证整份文件回滚；本次脚本逐列检查存在性，执行中断后可重跑。
迁移只增加字段/索引，保留已有记录；旧报告未知的统计区间保留 NULL，不猜测历史数据。

本次增加：报告区间、定时周报唯一周次、错误次数、方案调整申请时间和教师回复。
部署顺序：备份 → 停止旧后端 → 执行迁移 → 启动新后端 → 检查健康接口和登录。
在 Linux 上也可以按版本直接用 mysql 客户端执行 SQL；请保留执行记录，勿同时运行多个迁移进程。
