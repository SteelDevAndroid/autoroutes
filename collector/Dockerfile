# syntax=docker/dockerfile:1.7
# Contexte de build = racine du dépôt : docker build -f collector/Dockerfile -t autoroutes-collector .
# Compilation sur l'architecture de la machine de build (jar indépendant de la cible) : pas d'émulation pour l'image arm64.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY collector/pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY collector/src src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /src/target/supervision-collector-*.jar app.jar
USER app
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
