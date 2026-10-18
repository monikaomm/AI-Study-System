#!/bin/bash
# 演示数据（可选）：只在 MySQL 数据卷第一次初始化时运行（docker-entrypoint-initdb.d 按文件名顺序：
# 01 建表 → 02 基础数据 catalog.sql（科目 / 知识点 / 公共题库，总会导入）→ 03 本脚本）。
# .env 里 LOAD_DEMO_DATA=true 时导入 sql/seed.sql（演示账号 13800000001 / 13900000002 / 13700000003，密码 Test1234）；
# 正式部署设为 false。数据卷已存在时改这个开关不会补导，需要 docker compose down -v 后重来（会清空数据）。
# 本脚本可能被入口脚本 source 执行，所以不用 exit。
if [ "${LOAD_DEMO_DATA:-false}" = "true" ]; then
    echo "[init] LOAD_DEMO_DATA=true：导入演示数据 seed.sql"
    mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" --default-character-set=utf8mb4 "${MYSQL_DATABASE}" < /demo/seed.sql
else
    echo "[init] LOAD_DEMO_DATA 不是 true：不导入演示数据"
fi
