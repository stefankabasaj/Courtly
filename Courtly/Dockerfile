# Build with Maven already installed; the runtime needs only a JRE.
FROM maven:3.10.0-eclipse-temurin-27 AS builder
WORKDIR /app

# Copy wrapper and pom first so Docker caches the dependency layer
COPY pom.xml ./
RUN mvn dependency:go-offline -B --no-transfer-progress

# Source goes after deps -- only this layer rebuilds when code changes
COPY src ./src
RUN mvn clean package -DskipTests -B --no-transfer-progress

# Runtime stage
FROM eclipse-temurin:21-jre-alpine AS runtime-base

# Don't run as root
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app

USER appuser

# Heap up to 65% of the container's memory limit (the JVM reads the limit on its own)
ENV JAVA_OPTS="-XX:MaxRAMPercentage=65.0 -XX:+ExitOnOutOfMemoryError"
ENV JAVA_GC_LOGGING=""

EXPOSE 8080

# 90s start period gives Spring time to boot and connect to Postgres.
# wget is busybox's, already in the alpine base image
HEALTHCHECK --interval=30s --timeout=10s --start-period=90s --retries=3 \
    CMD wget -qO- http://localhost:8080/api/v1/health || exit 1

# Replace the shell so the JVM receives termination signals.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS $JAVA_GC_LOGGING -jar app.jar"]

# Package a previously verified jar without downloading build dependencies.
FROM runtime-base AS verified
COPY --chown=appuser:appgroup ci-artifacts/app.jar app.jar

# Default source build for local development.
FROM runtime-base AS runtime
COPY --from=builder --chown=appuser:appgroup /app/target/courtly-*.jar app.jar
