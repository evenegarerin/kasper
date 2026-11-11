# syntax=docker/dockerfile:1

ARG JDK_IMAGE=eclipse-temurin:21.0.13_9-jdk-noble
ARG JRE_IMAGE=eclipse-temurin:21.0.13_9-jre-noble

FROM ${JDK_IMAGE} AS build
WORKDIR /workspace/backend
ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.welcome=never"

COPY backend/gradlew backend/build.gradle.kts backend/settings.gradle.kts ./
COPY backend/gradle ./gradle
RUN --mount=type=cache,id=kasper-gradle,target=/root/.gradle,sharing=locked \
    ./gradlew --quiet dependencies --configuration runtimeClasspath > /dev/null

COPY schema/scan-v1.json /workspace/schema/scan-v1.json
COPY backend/src/main ./src/main
RUN --mount=type=cache,id=kasper-gradle,target=/root/.gradle,sharing=locked \
    ./gradlew --quiet bootJar -Pkotlin.compiler.execution.strategy=in-process \
 && find build/libs -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/kasper.jar \; \
 && java -Djarmode=tools -jar /workspace/kasper.jar extract --layers --destination /workspace/extracted

FROM ${JRE_IMAGE} AS runtime

LABEL org.opencontainers.image.title="kasper-backend" \
      org.opencontainers.image.description="Kasper backend (Spring Boot): stores technology graphs, mails vulnerability and EOL reports"

RUN groupadd --system --gid 10001 kasper \
 && useradd --system --uid 10001 --gid kasper --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin kasper \
 && mkdir -p /app/hook \
 && chmod 0755 /app /app/hook

WORKDIR /app

COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

ENV SPRING_PROFILES_ACTIVE=prod \
    KASPER_HOOK_DIR=/app/hook

USER 10001:10001
EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "--fail", "--silent", "--show-error", "--max-time", "2", "--output", "/dev/null", "http://127.0.0.1:8080/actuator/health"]

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Djava.io.tmpdir=/tmp", "-jar", "/app/kasper.jar"]
