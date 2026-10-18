#!/bin/bash
# 在本机（有 Docker 的开发机）构建镜像并打包，供上传到云服务器。不在服务器上构建：
# 服务器构建要下载 Maven / npm 依赖，慢且吃内存。
# 用法（仓库根目录）：./deploy/build-images.sh [标签，默认 年月日-时分]
# 产出（dist-deploy/，已在 .gitignore 中）：
#   study-plan-images-<标签>.tar.gz   两个镜像 study-plan-app:<标签>、study-plan-web:<标签>（gzip）
#   study-plan-config-<标签>.tar.gz   服务器需要的配置与脚本（不含 .env）
# 之后按 deploy/RUNBOOK.md「更新 / 回滚」上传并启动。
set -euo pipefail
export MSYS_NO_PATHCONV=1

tag="${1:-$(date +%Y%m%d-%H%M)}"
out=dist-deploy
mkdir -p "$out"

echo "构建镜像，标签 $tag ……"
IMAGE_TAG="$tag" docker compose build app web

images="$out/study-plan-images-$tag.tar.gz"
docker save "study-plan-app:$tag" "study-plan-web:$tag" | gzip > "$images"

config="$out/study-plan-config-$tag.tar.gz"
tar -czf "$config" docker-compose.yml docker-compose.prod.yml .env.example \
    sql/schema.sql sql/catalog.sql sql/seed.sql deploy/mysql/03-demo-seed.sh deploy/backup.sh deploy/RUNBOOK.md

echo
echo "完成："
ls -lh "$images" "$config"
echo
echo "上传到服务器（把 user@host 换成你的）："
echo "  scp $images $config user@host:/opt/study-plan/releases/"
