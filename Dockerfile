# ── Stage 1: Build ────────────────────────────────────────────────────────────
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /app

# Cache Maven dependencies separately (layer cache)
COPY pom.xml .
RUN mvn dependency:go-offline -B -q

# Build the application (skip tests — DB not available at build time)
COPY src ./src
RUN mvn package -DskipTests -B -q

# ── Stage 2: Runtime ───────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Non-root user for security
RUN addgroup -S spring && adduser -S spring -G spring

# Uploads directory (ephemeral on Render — replace with S3 for persistence)
RUN mkdir -p /app/uploads && chown spring:spring /app/uploads

COPY --from=build /app/target/*.jar app.jar
RUN chown spring:spring app.jar

USER spring

EXPOSE 8080

# Container-aware JVM sized for a 512 MB instance: a 75% heap left too little for metaspace, threads
# and image buffers, and the platform killed the process. SerialGC has the smallest footprint.
ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=55.0", \
  "-XX:+UseSerialGC", \
  "-Xss512k", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "app.jar"]
