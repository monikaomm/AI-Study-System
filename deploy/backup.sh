#!/bin/bash
# 备份 docker compose 部署的数据：数据库（mysqldump，gzip）+ 上传的图片（tar.gz）。
# 用法（在仓库根目录、栈运行中）：./deploy/backup.sh [备份目录，默认 ./backups]
# 每类保留最近 14 份；可配合 crontab 每天跑一次，例如：
#   0 3 * * * cd /opt/study-plan && ./deploy/backup.sh >> backups/backup.log 2>&1
# 还原见根目录 README「部署」。
set -euo pipefail
# Windows 的 Git Bash 会把 /data 之类的参数改写成 Windows 路径，这里关掉（Linux 上无影响）
export MSYS_NO_PATHCONV=1

dir="${1:-./backups}"
ts="$(date +%Y%m%d-%H%M%S)"
mkdir -p "$dir"
# 任何一步失败都删掉这次的半截文件，别留下假备份
trap 'rm -f "$dir/study_plan-$ts.sql.gz" "$dir/uploads-$ts.tar.gz"; echo "备份失败（栈是否在运行？）" >&2' ERR

docker compose exec -T db sh -c \
  'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --default-character-set=utf8mb4 "$MYSQL_DATABASE"' \
  2>/dev/null | gzip > "$dir/study_plan-$ts.sql.gz"
docker compose exec -T app tar -C /data -czf - uploads > "$dir/uploads-$ts.tar.gz"

# 导出为空（比如 mysqldump 没权限）也算失败
for f in "$dir/study_plan-$ts.sql.gz" "$dir/uploads-$ts.tar.gz"; do
    if [ "$(gzip -dc "$f" 2>/dev/null | head -c 1 | wc -c)" -eq 0 ]; then
        rm -f "$dir/study_plan-$ts.sql.gz" "$dir/uploads-$ts.tar.gz"
        echo "备份失败：$f 为空" >&2
        exit 1
    fi
done

ls -1t "$dir"/study_plan-*.sql.gz 2>/dev/null | tail -n +15 | xargs -r rm --
ls -1t "$dir"/uploads-*.tar.gz 2>/dev/null | tail -n +15 | xargs -r rm --
echo "已备份：$dir/study_plan-$ts.sql.gz、$dir/uploads-$ts.tar.gz"
