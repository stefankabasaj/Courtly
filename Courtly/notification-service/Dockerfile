# Build with Maven already installed; the runtime needs only a JRE.
FROM maven:3.10.2-eclipse-temurin-27 AS builder
WORKDIR /app

COPY pom.xml ./
RUN mvn dependency:go-offline -B --no-transfer-progress

COPY src ./src
RUN mvn clean package -DskipTests -B --no-transfer-progress

FROM eclipse-temurin:21-jre-alpine AS runtime-base

RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app

USER appuser

ENV JAVA_OPTS="-XX:MaxRAMPercentage=65.0 -XX:+ExitOnOutOfMemoryError"
ENV JAVA_GC_LOGGING=""

EXPOSE 8081

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8081/actuator/health || exit 1

# exec so java gets SIGTERM and Kafka gets a clean consumer shutdown
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS $JAVA_GC_LOGGING -jar app.jar"]

# Package a previously verified jar without downloading build dependencies.
FROM runtime-base AS verified
COPY --chown=appuser:appgroup ci-artifacts/app.jar app.jar

# Default source build for local development.
FROM runtime-base AS runtime
COPY --from=builder --chown=appuser:appgroup /app/target/courtly-notifications-*.jar app.jar
