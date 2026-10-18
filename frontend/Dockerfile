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
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 80
