# TASK-022 · Image backend cho staging trên Railway (ADR-E02 Decision 4 sửa 03/12/2026).
# Build bằng Gradle wrapper của repo; test đã chạy ở CI nên bỏ qua ở đây.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# Git lưu gradlew mode 100644: build từ checkout sạch (Railway) không có quyền chạy ⇒ đặt lại ở đây
RUN chmod +x gradlew
# Tải dependency trước để Docker giữ lớp cache khi chỉ đổi mã nguồn
RUN ./gradlew --no-daemon -q dependencies > /dev/null
COPY src/main src/main
COPY prompts prompts
RUN ./gradlew --no-daemon -q bootJar \
    && find build/libs -name '*.jar' ! -name '*-plain.jar' -exec cp {} /app.jar \;

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --home-dir /app app \
    && mkdir -p /app && chown app /app
WORKDIR /app
COPY --from=build /app.jar /app/app.jar
COPY --chmod=755 scripts/docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
USER app
ENTRYPOINT ["/usr/local/bin/docker-entrypoint.sh"]
