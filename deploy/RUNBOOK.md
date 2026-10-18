# 云服务器部署手册（从空的 Ubuntu / Debian 到 HTTPS 上线）

按顺序复制执行即可。约定：

- 服务器：香港或境外的轻量云主机，2 vCPU / 2 GB 内存 / 40 GB 以上磁盘，Ubuntu 24.04 或 Debian 12，有公网 IPv4。
  （内地服务器绑定域名要先做 ICP 备案，耗时数天，所以选境外。）
- 下文的 `demo.example.com` 换成你的域名，`203.0.113.10` 换成服务器 IP，`you@example.com` 换成你的邮箱，
  `20261018-1200` 换成你打包时的镜像标签。
- 服务器上用普通用户 `deploy` 操作，项目放在 `/opt/study-plan`。
- 带 `# 本机` 的命令在你自己的电脑上（Windows 用 Git Bash）执行，其余都在服务器上执行。

---

## 〇、事先准备

| 项 | 内容 |
|---|---|
| 云主机 | 见上；记下公网 IP |
| 安全组 / 防火墙规则（云控制台） | 入方向：**TCP 22 只允许你自己的 IP**（`curl -s ifconfig.me` 查看本机公网 IP；家里 IP 会变的话之后要改规则）；**TCP 80、443 允许 0.0.0.0/0**（有 IPv6 再加 ::/0）；其余全部拒绝。出方向：全部允许 |
| DNS | 在域名服务商添加 **A 记录** `demo.example.com → 203.0.113.10`，TTL 600。生效后本机 `nslookup demo.example.com` 能看到这个 IP 再继续第五步 |
| SSH 密钥 | 本机 `ssh-keygen -t ed25519`（已有可跳过），把 `~/.ssh/id_ed25519.pub` 的内容在云控制台创建主机时填进去（或第一次用控制台给的 root 密码登录后按第一步放进去） |
| 本机打包 | 本机装好 Docker Desktop，在仓库根目录执行 `./deploy/build-images.sh`，得到 `dist-deploy/` 下的两个文件（见下） |
| 要上传的文件 | 只有两个：`dist-deploy/study-plan-images-<标签>.tar.gz`（两个镜像，压缩后约 200 MB）、`dist-deploy/study-plan-config-<标签>.tar.gz`（compose 文件、建表与演示数据、脚本、本手册）。`.env` 不上传，在服务器上生成 |
| 要准备的值 | 域名、邮箱（Let's Encrypt 到期提醒）、站点访问账号 / 密码（Basic Auth）。数据库密码与 JWT 密钥在第四步自动生成 |

```bash
# 本机：在仓库根目录打包（约 10~15 分钟，主要是 Maven 下载依赖；之后有缓存会快很多）
./deploy/build-images.sh
```

---

## 一、登录服务器并加固

```bash
# 本机：第一次用 root 登录（换成你的 IP）
ssh root@203.0.113.10
```

```bash
# 建普通用户 deploy，复制 root 的公钥过去
adduser --disabled-password --gecos "" deploy
usermod -aG sudo deploy
echo "deploy ALL=(ALL) NOPASSWD:ALL" > /etc/sudoers.d/deploy && chmod 440 /etc/sudoers.d/deploy
mkdir -p /home/deploy/.ssh && cp /root/.ssh/authorized_keys /home/deploy/.ssh/
chown -R deploy:deploy /home/deploy/.ssh && chmod 700 /home/deploy/.ssh && chmod 600 /home/deploy/.ssh/authorized_keys
```

```bash
# SSH 只允许密钥登录、禁止 root 登录
cat > /etc/ssh/sshd_config.d/10-hardening.conf <<'EOF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
EOF
sshd -t && systemctl reload ssh
```

**先别关当前窗口**：另开一个本机终端执行 `ssh deploy@203.0.113.10`，能登录、`sudo -v` 不要密码，再关掉 root 的窗口。

```bash
# 以下都用 deploy 登录后执行
sudo apt-get update && sudo apt-get -y upgrade
sudo apt-get install -y ufw unattended-upgrades curl
# 主机防火墙（与云安全组双保险）。注意：Docker 发布的端口不经过 ufw，本项目只发布 80 / 443
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw --force enable
# 自动安装安全更新
sudo dpkg-reconfigure -f noninteractive unattended-upgrades
```

```bash
# 2 GB 交换空间：后端上限 768 MB + MySQL，2 GB 内存偏紧；宁可慢一点，也别让内存不足时 MySQL 被杀掉
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
echo 'vm.swappiness=10' | sudo tee /etc/sysctl.d/99-swappiness.conf && sudo sysctl --system
free -h
```

---

## 二、安装 Docker（开机自启）

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo systemctl enable --now docker
sudo usermod -aG docker deploy
exit
```

```bash
# 本机：重新登录让 docker 组生效
ssh deploy@203.0.113.10
```

```bash
docker compose version   # 需要 2.24.4 及以上
sudo mkdir -p /opt/study-plan/releases /var/www/certbot
sudo chown -R deploy:deploy /opt/study-plan
```

---

## 三、上传并载入镜像

```bash
# 本机：仓库根目录（换成你的标签和 IP）
scp dist-deploy/study-plan-images-20261018-1200.tar.gz dist-deploy/study-plan-config-20261018-1200.tar.gz deploy@203.0.113.10:/opt/study-plan/releases/
```

```bash
cd /opt/study-plan
tar -xzf releases/study-plan-config-20261018-1200.tar.gz
chmod +x deploy/*.sh deploy/mysql/*.sh
gunzip -c releases/study-plan-images-20261018-1200.tar.gz | docker load
docker image ls 'study-plan-*'
```

---

## 四、生成 .env

```bash
cd /opt/study-plan
cp .env.example .env
chmod 600 .env
set_env() { sed -i "s|^$1=.*|$1=$2|" .env; }
set_env MYSQL_ROOT_PASSWORD "$(openssl rand -hex 16)"
set_env DB_PASSWORD "$(openssl rand -hex 16)"
set_env JWT_SECRET "$(openssl rand -base64 48 | tr -d '\n')"
set_env WEB_PORT 80
set_env IMAGE_TAG 20261018-1200
set_env TLS_DOMAIN demo.example.com
set_env BASIC_AUTH_USER guest
set_env BASIC_AUTH_PASSWORD '换成站点访问密码'   # 不要含 $ | & 三个字符
set_env LOAD_DEMO_DATA true
set_env SMS_EXPOSE_CODE true
# 之后在这个目录直接用 docker compose 即自动叠加服务器配置（backup.sh 也一样）
echo 'COMPOSE_FILE=docker-compose.yml:docker-compose.prod.yml' >> .env
grep -vE 'PASSWORD|SECRET' .env | grep -v '^#' | grep -v '^$'
```

- `LOAD_DEMO_DATA=true`：演示站点，自带三端演示账号（密码 `Test1234`）；站点访问密码挡在前面，只知道 `Test1234` 进不来。
- `SMS_EXPOSE_CODE=true`：**仅限演示**。没有真实短信，注册 / 找回密码页会自动填入验证码。
- **不要演示数据**时：改为 `LOAD_DEMO_DATA=false`，并设置首个账号（库里没有任何用户时启动即创建，默认老师；已有用户则忽略）：

  ```bash
  set_env LOAD_DEMO_DATA false
  set_env BOOTSTRAP_PHONE 13800138000
  set_env BOOTSTRAP_PASSWORD '换成8到20位含字母和数字的密码'
  ```

  `LOAD_DEMO_DATA` 只在数据库第一次初始化时起作用；已经启动过、想改的话要 `docker compose down -v`（**会清空数据**）再重来。

---

## 五、第一次启动（先 HTTP）

```bash
cd /opt/study-plan
docker compose up -d
docker compose ps        # db、app 显示 healthy，web 为 running（首次约 1 分钟）
curl -sI http://demo.example.com | head -1     # 应为 401：站点访问密码已生效
```

此时 `TLS_DOMAIN` 已设但还没有证书，web 日志里会提示"先只开 HTTP"，正常。

---

## 六、签发 HTTPS 证书并开启 HTTPS

```bash
sudo apt-get install -y certbot
sudo certbot certonly --webroot -w /var/www/certbot -d demo.example.com \
  --email you@example.com --agree-tos --no-eff-email
cd /opt/study-plan && docker compose restart web
docker compose logs web | grep study-plan        # 应看到"HTTPS 已开启"
curl -sI http://demo.example.com | head -3       # 301 跳到 https
curl -sI https://demo.example.com | grep -iE '^HTTP|strict-transport'   # 401 + HSTS
```

**自动续期**：certbot 安装时自带 systemd 定时器（每天两次检查，到期前 30 天续期）。续期后要让 nginx 重新读证书：

```bash
sudo tee /etc/letsencrypt/renewal-hooks/deploy/reload-study-plan.sh > /dev/null <<'EOF'
#!/bin/sh
cd /opt/study-plan && docker compose exec -T web nginx -s reload
EOF
sudo chmod +x /etc/letsencrypt/renewal-hooks/deploy/reload-study-plan.sh
systemctl list-timers | grep certbot        # 能看到 certbot.timer
sudo certbot renew --dry-run                 # 模拟续期，应全部 success
```

---

## 七、验收

1. 浏览器打开 `https://demo.example.com`，先弹出站点访问密码（第四步设的），再到登录页。
2. 用 `13800000001` / `Test1234` 登录，学生首页正常；刷新 `/student/plan` 不 404；拍照录题上传一张图片成功。
3. 退出，用注册页"获取验证码"，验证码自动填入（`SMS_EXPOSE_CODE=true` 时）。

---

## 八、备份（每天自动 + 拉到本机）

```bash
cd /opt/study-plan && ./deploy/backup.sh      # 先手动跑一次，应生成 backups/ 下两个文件
( crontab -l 2>/dev/null; echo '0 3 * * * cd /opt/study-plan && ./deploy/backup.sh >> backups/backup.log 2>&1' ) | crontab -
crontab -l
```

服务器上的备份只能防误操作，防不了整台机器丢失，要**定期拉到别处**：

```bash
# 本机（Windows Git Bash 也可）：把服务器上的备份拉到本机
scp -r deploy@203.0.113.10:/opt/study-plan/backups ./server-backups-$(date +%Y%m%d)
```

```bash
# 有一台常开的 Linux / macOS 机器时，可以让它每天自动拉（crontab -e 加一行）
30 4 * * * rsync -az deploy@203.0.113.10:/opt/study-plan/backups/ $HOME/study-plan-backups/
```

还原方法见根目录 README「部署」里的"备份与还原"。

---

## 九、重启自检

```bash
sudo reboot
```

```bash
# 本机：一两分钟后重新登录
ssh deploy@203.0.113.10
```

```bash
cd /opt/study-plan && docker compose ps     # 三个服务都已自动起来（Docker 开机自启 + restart: unless-stopped）
```

---

## 十、更新与回滚

镜像都带日期标签，服务器上保留旧镜像，回滚就是把 `IMAGE_TAG` 改回去：

```bash
# 本机：打新版本并上传
./deploy/build-images.sh
scp dist-deploy/study-plan-images-<新标签>.tar.gz dist-deploy/study-plan-config-<新标签>.tar.gz deploy@203.0.113.10:/opt/study-plan/releases/
```

```bash
cd /opt/study-plan
./deploy/backup.sh                                   # 更新前先备份
tar -xzf releases/study-plan-config-<新标签>.tar.gz   # 更新 compose 文件与脚本（不会覆盖 .env）
gunzip -c releases/study-plan-images-<新标签>.tar.gz | docker load
sed -i 's|^IMAGE_TAG=.*|IMAGE_TAG=<新标签>|' .env
docker compose up -d
```

```bash
# 回滚：改回上一个标签
sed -i 's|^IMAGE_TAG=.*|IMAGE_TAG=<上一个标签>|' .env
docker compose up -d
```

- 回滚只换程序，不动数据库；将来如果某个版本改了表结构，回滚前要先用备份还原数据库。
- 旧镜像占磁盘，确认新版本没问题后可删掉更早的：`docker image ls 'study-plan-*'`，`docker image rm study-plan-app:<旧标签> study-plan-web:<旧标签>`。

---

## 排查

| 现象 | 看什么 |
|---|---|
| 打开站点没有弹出访问密码 | `.env` 的 `BASIC_AUTH_USER` / `BASIC_AUTH_PASSWORD` 是否为空；`docker compose logs web` |
| 页面能打开，接口报"站点需要访问密码" | 浏览器没带上访问 cookie：刷新页面重新输入访问密码 |
| HTTPS 打不开 | `docker compose logs web` 是否提示"还没有证书"；`sudo ls /etc/letsencrypt/live/` |
| 后端起不来 | `docker compose logs app`；常见是 `.env` 里 `JWT_SECRET` 太短、`BOOTSTRAP_*` 格式不对（日志会写明） |
| 验证码在哪 | 没开 `SMS_EXPOSE_CODE` 时在 `docker compose logs app \| grep Mock` |
| 磁盘满 | `df -h`、`docker system df`；日志已按 10 MB × 5 轮转，多半是旧镜像或备份 |
