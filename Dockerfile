FROM node:24-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-21 AS backend
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY src/ ./src/
COPY --from=frontend /build/frontend/dist/ ./frontend/dist/
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app
COPY --from=backend /build/target/footballverse-0.0.1-SNAPSHOT.jar /app/footballverse.jar
COPY datasets/*.json /app/datasets/
COPY datasets/portraits-v4/ /app/datasets/portraits-v4/
ENV SPRING_PROFILES_ACTIVE=render \
    FOOTBALLVERSE_DATASETS=/app/datasets \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60.0 -XX:+UseSerialGC -XX:ActiveProcessorCount=2"
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/footballverse.jar"]
