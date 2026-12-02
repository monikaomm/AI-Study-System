#!/usr/bin/env bash
# 在云服务器上把 /opt/study-plan 更新到 Gitee 上的最新代码。
#
# 适用场景：服务器常开、不走「本机打镜像再上传」那套。
# 做法：拉最新源码 → 跑增量迁移 → 在本机构建镜像（带新标签）→ 切标签重启。
#
# 用法（服务器上）：bash /opt/study-plan/src/deploy/update-from-git.sh
# 中途任何一步失败都会停下，不会半途切到新镜像；回滚见脚本末尾。
set -euo pipefail

BASE=/opt/study-plan
SRC=$BASE/src
REPO=https://gitee.com/refeifei/ai-error-collection-and-personalized-study-plan-system.git
TAG=$(date +%Y%m%d-%H%M)

if [ -t 1 ]; then G='\033[1;32m'; R='\033[1;31m'; N='\033[0m'; else G=''; R=''; N=''; fi
say() { printf '\n%s==> %s%s\n' "$G" "$*" "$N"; }
die() { printf '\n%s!! %s%s\n' "$R" "$*" "$N" >&2; exit 1; }

cd "$BASE" || die "找不到 $BASE"

# ---------------------------------------------------------------- 0. 前置检查
say "0/6 检查环境"
[ -f "$BASE/.env" ] || die "$BASE/.env 不存在"
[ -f "$BASE/docker-compose.prod.yml" ] || die "缺少 docker-compose.prod.yml"
docker compose version >/dev/null || die "docker compose 不可用"

free -m | awk '/Swap:/ { if ($2 < 1024) print "!! 交换空间不足 1G，2C4G 构建可能被杀；建议先建 swap（见 RUNBOOK 第一节）" }'
df -h / | awk '/\// { if ($4 ~ /G$/ && $4+0 < 5) print "!! 根分区剩余不足 5G，构建可能失败" }'
command -v git >/dev/null || die "没装 git：sudo apt-get install -y git"

# .env 可能是从 Windows 传上来的（CRLF）。直接 source 会把 \r 当成命令执行，
# 在 set -e 下会让脚本中途退出；这里先原地转成 LF 并留备份。
if grep -q $'\r' "$BASE/.env" 2>/dev/null; then
  cp -a "$BASE/.env" "$BASE/.env.crlf.$(date +%Y%m%d-%H%M%S)"
  sed -i 's/\r$//' "$BASE/.env"
  echo "    .env 含 Windows 换行，已转成 LF（原文件已备份）"
fi

# 记下当前标签，回滚时用
OLD_TAG=$(grep -E '^IMAGE_TAG=' "$BASE/.env" | cut -d= -f2- || true)
[ -n "$OLD_TAG" ] || OLD_TAG=latest
echo "    当前镜像标签：$OLD_TAG"
echo "    本次新标签：  $TAG"

# ---------------------------------------------------------------- 1. 备份
say "1/6 备份数据库与上传文件"
./deploy/backup.sh || die "备份失败，先解决再继续"

# ---------------------------------------------------------------- 2. 取源码
say "2/6 拉取最新代码"
if [ -d "$SRC/.git" ]; then
  cd "$SRC"
  git fetch --prune origin
  git reset --hard origin/main          # 服务器上不做本地修改，直接对齐远端
  echo "    当前提交：$(git log --oneline -1)"
else
  git clone --depth 1 "$REPO" "$SRC"
  cd "$SRC"
  echo "    已克隆：$(git log --oneline -1)"
fi

# ---------------------------------------------------------------- 3. 迁移
say "3/6 执行数据库增量迁移（可重复执行）"
# 再从 LF 化的副本里读变量，避免任何残留的 \r 混进密码
ENV_LF=$(mktemp)
sed 's/\r$//' "$BASE/.env" > "$ENV_LF"
set -a; . "$ENV_LF"; set +a
rm -f "$ENV_LF"
for f in "$SRC"/sql/migrations/V*.sql; do
  [ -e "$f" ] || continue
  name=$(basename "$f")
  if docker compose -f "$BASE/docker-compose.yml" -f "$BASE/docker-compose.prod.yml" \
       exec -T db mysql -uroot -p"$MYSQL_ROOT_PASSWORD" study_plan < "$f" 2>/tmp/mig_err.txt; then
    echo "    ✓ $name"
  else
    echo "    ✗ $name"
    cat /tmp/mig_err.txt
    die "迁移失败；已备份，可修复后重跑本脚本（迁移语句是幂等的）"
  fi
done

# ---------------------------------------------------------------- 4. 构建
say "4/6 构建镜像（首次较慢，之后有缓存会快）"
cd "$SRC"
# 关键 1：把新标签作为环境变量传进去（shell 变量优先于 .env），
#         这样构建出来的就是 study-plan-app:$TAG，旧的 $OLD_TAG 保持不动，才回滚得回去。
# 关键 2：只用基础 compose 文件。prod 覆盖文件里写着 build: !reset null，
#         它的设计前提是"镜像在本机构建好再上传"，叠加后 compose 会认为没有可构建的服务。
IMAGE_TAG="$TAG" docker compose --env-file "$BASE/.env" -f docker-compose.yml build app web
# 不要直接接 head：set -o pipefail 下 head 提前关闭管道会让 docker 收到 SIGPIPE，
# 整条管道返回非零，脚本就在这里悄悄退出了（踩过一次）。
docker image ls 'study-plan-*' --format '{{.Repository}}:{{.Tag}}' | sort | tail -6 || true

# ---------------------------------------------------------------- 5. 切换
say "5/6 切换镜像标签并重启"
cd "$BASE"
sed -i "s|^IMAGE_TAG=.*|IMAGE_TAG=$TAG|" .env
# 必须再 export 一次：第 3 步为读密码 source 了 .env，把旧的 IMAGE_TAG 也导进了环境变量，
# 而 shell 变量优先级高于 .env —— 不覆盖的话 compose 仍按旧标签认为"无需变更"，
# 结果是脚本打印"更新完成"，但容器根本没换镜像（踩过一次）。
export IMAGE_TAG="$TAG"
docker compose up -d
sleep 8
docker compose ps

# ---------------------------------------------------------------- 6. 验收
say "6/6 健康检查"
ok=0
for i in $(seq 1 12); do
  if curl -fsS "http://127.0.0.1:${WEB_PORT:-8000}/api/health" >/dev/null 2>&1; then ok=1; break; fi
  if curl -fsSk "https://127.0.0.1/api/health" >/dev/null 2>&1; then ok=1; break; fi
  sleep 5
done

if [ "$ok" = 1 ]; then
  echo
  echo "    后端健康检查通过"
  curl -fsS "http://127.0.0.1:${WEB_PORT:-8000}/api/health" 2>/dev/null || \
    curl -fsSk "https://127.0.0.1/api/health"
  echo
  echo "    前端资源（应能看到新的 js 文件名）："
  curl -fsSk "https://127.0.0.1/" 2>/dev/null | grep -o '/assets/index-[^"]*\.js' | head -2 || true
  echo
  echo "更新完成。浏览器打开后按 Ctrl+Shift+R 强刷。"
else
  echo "    健康检查没通过，看日志："
  docker compose logs --tail=60 app
  echo
  echo "    回滚到上一个版本："
  echo "      cd $BASE && sed -i 's|^IMAGE_TAG=.*|IMAGE_TAG=$OLD_TAG|' .env && docker compose up -d"
  exit 1
fi

cat <<EOF

────────────────────────────────────────────
本次标签      $TAG
上一个标签    $OLD_TAG

回滚：
  cd $BASE
  sed -i 's|^IMAGE_TAG=.*|IMAGE_TAG=$OLD_TAG|' .env
  docker compose up -d

清理旧镜像（确认新版没问题后）：
  docker image ls 'study-plan-*'
  docker image rm study-plan-app:<旧标签> study-plan-web:<旧标签>
────────────────────────────────────────────
EOF
