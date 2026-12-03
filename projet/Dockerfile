# syntax=docker/dockerfile:1
# Image d'un service du projet (partie 6.2). Un seul Dockerfile pour tous les
# modules, choisi par l'argument MODULE :
#   docker build --build-arg MODULE=philosopher-service -t philosopher-service projet
#
# Multi-etapes : la premiere image (JDK + Maven) compile, la seconde (JRE seul)
# n'embarque que le jar. L'image finale ne contient ni le code source ni Maven.

# ---------- etape 1 : compilation ----------
FROM eclipse-temurin:21-jdk AS build
ARG MODULE
WORKDIR /src
COPY . .
# Cache du depot Maven entre deux constructions (BuildKit)
RUN --mount=type=cache,target=/root/.m2 \
    chmod +x mvnw && ./mvnw -B -q -DskipTests -pl ${MODULE} -am package

# ---------- etape 2 : execution ----------
FROM eclipse-temurin:21-jre
ARG MODULE
WORKDIR /app
COPY --from=build /src/${MODULE}/target/${MODULE}-0.0.1-SNAPSHOT.jar app.jar
# Ne pas tourner en root dans le conteneur
RUN useradd --system --no-create-home app
USER app
# Le tas s'adapte a la limite memoire du conteneur (Kubernetes)
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
