# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /build

COPY pom.xml .
RUN mvn -B -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre

WORKDIR /app

ENV TZ=Asia/Shanghai
ENV SERVER_ADDRESS=0.0.0.0
ENV SERVER_PORT=8090
ENV MANAGEMENT_PORT=8091
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8"

RUN groupadd --system app \
    && useradd --system --gid app --home-dir /app --no-create-home \
       --shell /usr/sbin/nologin app

COPY --from=build /build/target/*.jar /app/app.jar

RUN chown -R app:app /app

USER app

EXPOSE 8090

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
