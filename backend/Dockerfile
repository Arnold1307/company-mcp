# Multi-stage build: compile in Maven image, run in JRE image

FROM scratch AS sdlc_m2
COPY pom.xml /pom.xml.keep

# Stage 1: Build
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY --from=sdlc_m2 / /root/.m2/repository/de/sdlc/
RUN find /root/.m2/repository/de/sdlc -name '_remote.repositories' -delete || true
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -q

# Stage 2: Runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /build/target/tpr-platform-*.jar app.jar

# Health check
HEALTHCHECK --interval=10s --timeout=5s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:8080/actuator/health || exit 1

# Run Spring Boot application
ENTRYPOINT ["java", "-jar", "app.jar"]
