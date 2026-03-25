# =============================================================================
# Dockerfile — Read-Heavy Content Delivery Platform (Spring Boot)
# =============================================================================
# Multi-stage build:
#   Stage 1 (build): JDK + Maven → compile + package → app.jar
#   Stage 2 (runtime): JRE only → chạy app.jar
#
# Tại sao multi-stage:
#   - Image nhỏ hơn: ~200MB (JRE) thay vì ~500MB (JDK + Maven + source)
#   - Bảo mật: source code không tồn tại trong production image
#   - Docker layer caching: dependency layer tách riêng → rebuild nhanh khi chỉ đổi code
# =============================================================================

# ---------------------------------------------------------------------------
# Stage 1: Build
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jdk-alpine AS build

WORKDIR /app

# Copy Maven Wrapper + pom.xml TRƯỚC → Docker cache dependencies layer
# Nếu pom.xml không đổi → Docker skip download dependencies (cache hit)
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .

# Download dependencies (cached layer)
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy source code SAU → chỉ layer này rebuild khi code thay đổi
COPY src src

# Package: tạo executable JAR, skip tests (test chạy riêng trong CI)
RUN ./mvnw package -DskipTests -B

# ---------------------------------------------------------------------------
# Stage 2: Runtime
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# Tạo non-root user cho security (best practice)
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# Copy JAR từ build stage
COPY --from=build /app/target/*.jar app.jar

# Đổi sang non-root user
USER appuser

# JVM flags tối ưu cho container:
#   -XX:+UseContainerSupport: JVM đọc đúng memory limit từ cgroup (Docker)
#   -XX:MaxRAMPercentage=75: dùng tối đa 75% RAM container cho heap
#   -Djava.security.egd: random number generator nhanh hơn (tránh blocking)
ENTRYPOINT ["java", \
    "-XX:+UseContainerSupport", \
    "-XX:MaxRAMPercentage=75.0", \
    "-Djava.security.egd=file:/dev/./urandom", \
    "-jar", "app.jar"]

EXPOSE 8080
