# Multi-stage build: compile in Maven image, run in JRE image
#
# The build needs the internal de.sdlc:sdlc-contracts artifact. It is supplied as the named
# build context "sdlc_m2" (see docker-compose.yml, SDLC_M2_DIR; default: the local Maven repo
# under de/sdlc). The context is only read here, so no separate scratch stage is needed.

# Stage 1: Build
FROM maven:3.10.2-eclipse-temurin-27 AS builder
WORKDIR /build
COPY --from=sdlc_m2 / /root/.m2/repository/de/sdlc/
RUN find /root/.m2/repository/de/sdlc -name '_remote.repositories' -delete || true
COPY pom.xml .
COPY libs ./libs
COPY checkstyle.xml .
COPY src ./src
RUN mvn clean package -DskipTests -q

# Stage 2: Runtime
FROM eclipse-temurin:25-jre-alpine
# Apply Alpine security updates (openssl/libcrypto3, busybox) and run as unprivileged user.
RUN apk upgrade --no-cache && addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=builder /build/target/tpr-platform-*.jar app.jar
USER app

# Health check
HEALTHCHECK --interval=10s --timeout=5s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:8080/actuator/health || exit 1

# Run Spring Boot application
ENTRYPOINT ["java", "-jar", "app.jar"]
