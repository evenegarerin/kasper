# syntax=docker/dockerfile:1
#
# Kasper backend image. Build from the REPO ROOT (the build needs ../schema/scan-v1.json):
#   docker build -f backend/Dockerfile -t kasper-backend:local .
# The build context is filtered by backend/Dockerfile.dockerignore (allowlist: backend sources + schema).
#
# Runtime configuration comes only from environment variables (see backend/src/main/resources/application*.yml).
# Never pass secrets as build args.

ARG JDK_IMAGE=eclipse-temurin:21.0.13_9-jdk-noble
ARG JRE_IMAGE=eclipse-temurin:21.0.13_9-jre-noble

# --- Build: compile with the Gradle wrapper, then split the Boot jar into cacheable layers ---
FROM ${JDK_IMAGE} AS build
WORKDIR /workspace/backend
ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.welcome=never"

# Wrapper and build scripts first: the Gradle distribution and dependencies are resolved once and kept in the
# BuildKit cache mount, so source edits don't re-download them.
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

# --- Runtime: JRE only, non-root, no build tools or sources ---
FROM ${JRE_IMAGE} AS runtime

LABEL org.opencontainers.image.title="kasper-backend" \
      org.opencontainers.image.description="Kasper backend (Spring Boot): stores technology graphs, mails vulnerability and EOL reports"

RUN groupadd --system --gid 10001 kasper \
 && useradd --system --uid 10001 --gid kasper --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin kasper \
 && mkdir -p /app/hook \
 && chmod 0755 /app /app/hook

WORKDIR /app

# Least-changing layers first. Files stay root-owned and world-readable: the app can't rewrite its own code.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

# Hook files are mounted read-only at /app/hook at runtime.
ENV SPRING_PROFILES_ACTIVE=prod \
    KASPER_HOOK_DIR=/app/hook

USER 10001:10001
EXPOSE 8080

# The JRE image ships curl. start-period covers Flyway migrations on first start.
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "--fail", "--silent", "--show-error", "--max-time", "2", "--output", "/dev/null", "http://127.0.0.1:8080/actuator/health"]

# Exec form: java is PID 1 and receives SIGTERM, which triggers Spring's graceful shutdown (server.shutdown=graceful).
# Heap is sized from the container memory limit. Extra JVM flags can be passed via JAVA_TOOL_OPTIONS.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Djava.io.tmpdir=/tmp", "-jar", "/app/kasper.jar"]
