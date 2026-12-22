FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
# Downloads dependencies in a cached layer, the real build below shows any error
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null || true

COPY src ./src
RUN ./gradlew buildFatJar --no-daemon

FROM eclipse-temurin:25-jre
WORKDIR /app

RUN useradd --system --uid 10001 bloomit
COPY --from=build /app/build/libs/*-all.jar app.jar
USER bloomit

EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
