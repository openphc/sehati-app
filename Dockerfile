# Sehati: one container with the Spring Boot backend and the React PWA (AD-1).

# 1. PWA (manifest + service worker)
FROM node:24-alpine AS frontend
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# 2. Backend jar, with the PWA as static resources
FROM gradle:9.9.3-jdk21 AS backend
WORKDIR /src/backend
COPY backend/ ./
COPY --from=frontend /src/frontend/dist/ src/main/resources/static/
RUN gradle bootJar -PskipFrontend --no-daemon -q

# 3. Runtime
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 sehati
COPY --from=backend /src/backend/build/libs/sehati-app.jar /app/app.jar
USER sehati
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
