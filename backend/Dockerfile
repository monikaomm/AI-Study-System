# 后端镜像：Maven 构建 → JRE 运行。在仓库根目录用 docker compose 构建，见根目录 README「部署」。
# 测试要连 MySQL，镜像构建时不跑（也不编译）测试；测试在本机用 run-tests.ps1 跑。

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
# 先只拷 pom 下载依赖：代码改动时这一层可以复用缓存
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine
# tzdata：让 TZ=Asia/Shanghai 生效（日志时间为北京时间；业务时钟本身固定用 Asia/Shanghai，不依赖它）
RUN apk add --no-cache tzdata \
    && addgroup -S app && adduser -S app -G app \
    && mkdir -p /data/uploads && chown app:app /data/uploads
ENV TZ=Asia/Shanghai \
    UPLOAD_DIR=/data/uploads
WORKDIR /app
COPY --from=build /src/target/study-plan-backend-*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
