# syntax=docker/dockerfile:1

# --- Stage 1: Build from source with Maven & JDK 21 (default CI / standard build) ---
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /workspace

COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B package -DskipTests

# --- Shared Non-Root Runtime Base (JRE 21 Alpine, numeric UID 1001 for K8s runAsNonRoot) ---
FROM eclipse-temurin:21-jre-alpine AS runtime-base
WORKDIR /app

RUN addgroup -S -g 1001 appgroup && adduser -S -u 1001 -G appgroup appuser

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health/readiness | grep -q '"UP"' || exit 1

ENTRYPOINT ["java", \
  "-XX:MaxRAMPercentage=75.0", \
  "-XX:+UseG1GC", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "/app/app.jar"]

# --- Optional Prebuilt Target (for air-gapped / corporate TLS-inspection hosts after `mvn package`) ---
FROM runtime-base AS runtime-prebuilt
COPY --chown=1001:1001 target/spin-the-wheel-*.jar /app/app.jar
USER 1001:1001

# --- Default Production Runtime Stage (multi-stage build from source) ---
FROM runtime-base AS runtime
COPY --from=builder --chown=1001:1001 /workspace/target/spin-the-wheel-*.jar /app/app.jar
USER 1001:1001
