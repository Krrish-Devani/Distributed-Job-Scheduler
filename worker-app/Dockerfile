# Build context is the repository root:  docker build -f worker-app/Dockerfile .

# ---- Stage 1: build the jar ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY scheduler-app/pom.xml scheduler-app/pom.xml
COPY worker-app/pom.xml worker-app/pom.xml
RUN mvn -B -q -pl worker-app -am dependency:go-offline
COPY common/src common/src
COPY worker-app/src worker-app/src
RUN mvn -B -q -pl worker-app -am -DskipTests package

# ---- Stage 2: small runtime image, non-root ----
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /build/worker-app/target/worker-app-*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
