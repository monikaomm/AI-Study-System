# 前端镜像：Node 构建 dist → nginx 托管静态文件，并把 /api 反向代理到后端容器（同源，不需要跨域）。
# 在仓库根目录用 docker compose 构建，见根目录 README「部署」。

# Vite 8 要求 Node ^20.19 或 >=22.12
FROM node:24-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
# 站点主体 + 启动时按环境变量生成 server 块（HTTP / HTTPS）、安全头与站点访问密码，见 nginx/40-study-plan.sh
COPY nginx/site.conf /etc/nginx/study-plan/site.conf
COPY nginx/40-study-plan.sh /docker-entrypoint.d/40-study-plan.sh
RUN chmod +x /docker-entrypoint.d/40-study-plan.sh && mkdir -p /var/www/certbot
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 80 443
