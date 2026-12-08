# ---------- 构建阶段 ----------
# 在镜像内完成 Maven 打包，云上/CI 构建时不再需要宿主机先执行 mvn package
FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /build

# 先复制 pom.xml，利用 Docker 层缓存减少重复下载依赖
COPY pom.xml .
RUN mvn -B -DskipTests dependency:go-offline

# 再复制源码并打包
COPY src ./src

# 本地 application.properties 不进入构建上下文；
# 使用不含密钥的模板作为容器默认配置，运行时由环境变量覆盖。
RUN cp src/main/resources/application-example.properties \
       src/main/resources/application.properties

RUN mvn -B -DskipTests package

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre

WORKDIR /app

# 应用使用 LocalDateTime 记录时间，统一使用东八区
ENV TZ=Asia/Shanghai
ENV SERVER_ADDRESS=0.0.0.0
ENV SERVER_PORT=8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8"

# 使用非 root 用户运行
RUN groupadd --system app \
    && useradd --system --gid app --home-dir /app --no-create-home \
       --shell /usr/sbin/nologin app

COPY --from=build /build/target/*.jar /app/app.jar

RUN chown -R app:app /app

USER app

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
