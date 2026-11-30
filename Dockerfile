# Etapa 1: construcción
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

COPY .mvn/ .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

COPY src ./src
RUN ./mvnw clean package -DskipTests -B

# Etapa 2: ejecución
FROM eclipse-temurin:21-jre-alpine
# Sin privilegios: si alguien llega a ejecutar código en el contenedor, no es root.
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build --chown=app:app /app/target/*.jar app.jar
USER app

# Medido con 512 MB y 1 CPU, los límites de Render gratuito (docs/contenedores.md):
# - MaxRAMPercentage=50: heap de 248 MiB en vez de 124 MiB (el 25 % por defecto). Más no cabe:
#   metaspace, code cache e hilos ocupan unos 150 MiB fuera del heap.
# - TieredStopAtLevel=1: solo el compilador C1. Arranque de 75 s a 35 s y 50 MiB menos; en
#   régimen estable las respuestas son un 19 % más lentas.
# - ExitOnOutOfMemoryError: sin heap, el proceso termina y la plataforma lo reinicia, en lugar
#   de seguir vivo respondiendo errores.
# Una variable JAVA_TOOL_OPTIONS en Render o en compose reemplaza esta línea completa.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"

# Documentativo: en local/docker-compose la app escucha en 8080 (no se define
# PORT). En Render, la plataforma inyecta su propia variable de entorno PORT
# en el contenedor y la app la respeta (server.port=${PORT:8080} en
# application.yml) — el puerto real en ese caso NO es este 8080.
EXPOSE 8080
# Para docker compose; Render ignora esta instrucción y usa su propio Health Check Path.
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
    CMD wget -q --spider http://localhost:${PORT:-8080}/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
