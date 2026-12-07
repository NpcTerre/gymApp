# Imagen única: la PWA compilada se sirve desde el propio Spring Boot (mismo
# dominio, sin CORS, cookie SameSite=Strict). Tres etapas para que la imagen
# final sólo lleve el JRE y el .jar.

# 1. PWA
FROM node:22-alpine AS frontend
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# 2. Backend (con la PWA dentro, en static/)
FROM eclipse-temurin:21-jdk-alpine AS backend
WORKDIR /src/backend
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY backend/src src
COPY --from=frontend /src/frontend/dist src/main/resources/static
# Los tests ya pasan en CI (necesitan Docker para PostgreSQL)
RUN ./mvnw -B -q -DskipTests package && cp target/gymapp-*.jar /app.jar

# 3. Ejecución
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
COPY --from=backend /app.jar app.jar
# Pensado para 512 MB de RAM (plan gratuito): heap acotado, GC serie, arranque rápido
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
