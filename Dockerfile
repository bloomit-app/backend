FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
# Downloads dependencies in a cached layer, the real build below shows any error
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null || true

COPY src ./src
RUN ./gradlew buildFatJar --no-daemon

FROM eclipse-temurin:25-jre

# Commit of the image, read by bloomit-deploy to pin the deployed version
ARG GIT_SHA=unknown
LABEL org.opencontainers.image.source="https://github.com/bloomit-app/backend" \
      org.opencontainers.image.revision="${GIT_SHA}" \
      org.opencontainers.image.title="Bloomit API"

WORKDIR /app

RUN useradd --system --uid 10001 bloomit
COPY --from=build /app/build/libs/*-all.jar app.jar
# Reference schema, copied out by the server setup script for the first start of PostgreSQL
COPY database/init.sql /app/database/init.sql
USER bloomit

# 8080: public API, 8081: admin panel (never published, reached by the reverse proxy only)
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
