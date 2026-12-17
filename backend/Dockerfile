# syntax=docker/dockerfile:1

# One Dockerfile for both components; pick the Gradle module with --build-arg MODULE=api|worker.

FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
ARG MODULE
WORKDIR /app

COPY gradlew ./
COPY gradle ./gradle
COPY build.gradle.kts settings.gradle.kts ./
COPY api/build.gradle.kts ./api/
COPY worker/build.gradle.kts ./worker/
COPY shared/build.gradle.kts ./shared/

COPY shared/src ./shared/src
COPY ${MODULE}/src ./${MODULE}/src
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon --max-workers=2 :${MODULE}:bootJar

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
ARG MODULE
WORKDIR /app

RUN useradd --system --create-home appuser
USER appuser

COPY --from=build /app/${MODULE}/build/libs/${MODULE}-*.jar app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]
