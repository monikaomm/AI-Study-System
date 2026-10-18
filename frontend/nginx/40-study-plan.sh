#!/bin/sh
# nginx 容器启动时生成站点配置（官方镜像会先执行 /docker-entrypoint.d/ 下的脚本再启动 nginx）。
# 环境变量（都可为空）：
#   TLS_DOMAIN           域名；且 /etc/letsencrypt/live/<域名>/ 下已有证书时启用 HTTPS（80 只做跳转与证书验证）
#   BASIC_AUTH_USER      站点访问账号；为空则不加访问密码
#   BASIC_AUTH_PASSWORD  站点访问密码
set -eu

S=/etc/nginx/snippets
mkdir -p "$S"

tls=no
if [ -n "${TLS_DOMAIN:-}" ]; then
    if [ -f "/etc/letsencrypt/live/$TLS_DOMAIN/fullchain.pem" ] && [ -f "/etc/letsencrypt/live/$TLS_DOMAIN/privkey.pem" ]; then
        tls=yes
    else
        echo "[study-plan] TLS_DOMAIN=$TLS_DOMAIN 但还没有证书，先只开 HTTP（签好证书后 docker compose restart web）"
    fi
fi

# ---- 安全响应头（HTTPS 时加 HSTS）
{
    echo 'add_header X-Content-Type-Options "nosniff" always;'
    echo 'add_header X-Frame-Options "SAMEORIGIN" always;'
    echo 'add_header Referrer-Policy "strict-origin-when-cross-origin" always;'
    if [ "$tls" = yes ]; then
        echo 'add_header Strict-Transport-Security "max-age=31536000" always;'
    fi
} > "$S/security-headers.conf"

# ---- 站点访问密码
if [ -n "${BASIC_AUTH_USER:-}" ]; then
    if [ -z "${BASIC_AUTH_PASSWORD:-}" ]; then
        echo "[study-plan] 设置了 BASIC_AUTH_USER 却没有 BASIC_AUTH_PASSWORD" >&2
        exit 1
    fi
    printf '%s:%s\n' "$BASIC_AUTH_USER" "$(cryptpw -m sha512 "$BASIC_AUTH_PASSWORD")" > /etc/nginx/.htpasswd
    chmod 640 /etc/nginx/.htpasswd
    chown root:nginx /etc/nginx/.htpasswd
    # 接口用的 cookie 值由账号密码算出：重启 nginx 不变（不会把已登录的人踢掉），不知道密码也算不出来
    gate=$(printf '%s:%s:study-plan-gate' "$BASIC_AUTH_USER" "$BASIC_AUTH_PASSWORD" | sha256sum | cut -c1-48)
    secure=""
    [ "$tls" = yes ] && secure="; Secure"
    echo 'auth_basic "错题本 · 演示站点";' > "$S/basic-auth.conf"
    echo 'auth_basic_user_file /etc/nginx/.htpasswd;' >> "$S/basic-auth.conf"
    # 只有通过 Basic Auth（$remote_user 非空）才下发 cookie。
    # 不能用无条件的 add_header ... always：那样 401 响应里也会带着 cookie，
    # 任何人请求一次首页就能拿到接口通行证，站点访问密码对 /api/ 形同虚设。
    # map 必须放在 http 级，所以写到 conf.d 而不是 snippets。
    cat > /etc/nginx/conf.d/00-gate-cookie.conf <<GATEMAP
map \$remote_user \$sp_gate_cookie {
    ""      "";
    default "sp_gate=$gate; Path=/; HttpOnly; SameSite=Strict$secure";
}
GATEMAP
    echo 'add_header Set-Cookie $sp_gate_cookie always;' > "$S/gate-cookie.conf"
    # default_type 只影响 nginx 自己返回的内容（这里的 403），转发给后端的响应仍用后端的 Content-Type
    cat > "$S/api-gate.conf" <<GATE
default_type "application/json; charset=utf-8";
if (\$cookie_sp_gate != "$gate") {
    return 403 '{"code":"SITE_LOCKED","message":"站点需要访问密码：请刷新页面后输入"}';
}
GATE
    echo "[study-plan] 站点访问密码已开启（账号 $BASIC_AUTH_USER）"
else
    : > "$S/basic-auth.conf"
    : > "$S/gate-cookie.conf"
    : > "$S/api-gate.conf"
    rm -f /etc/nginx/conf.d/00-gate-cookie.conf
fi

# ---- server 块
if [ "$tls" = yes ]; then
    cat > /etc/nginx/conf.d/default.conf <<CONF
server {
    listen 80;
    server_name _;
    server_tokens off;
    location ^~ /.well-known/acme-challenge/ {
        root /var/www/certbot;
        default_type text/plain;
        try_files \$uri =404;
    }
    location / {
        return 301 https://\$host\$request_uri;
    }
}

server {
    listen 443 ssl;
    http2 on;
    server_name $TLS_DOMAIN;
    ssl_certificate /etc/letsencrypt/live/$TLS_DOMAIN/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/$TLS_DOMAIN/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_session_cache shared:SSL:10m;
    ssl_session_timeout 1d;
    include /etc/nginx/study-plan/site.conf;
}
CONF
    echo "[study-plan] HTTPS 已开启：$TLS_DOMAIN"
else
    cat > /etc/nginx/conf.d/default.conf <<CONF
server {
    listen 80;
    server_name _;
    include /etc/nginx/study-plan/site.conf;
}
CONF
fi
