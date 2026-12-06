FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml ./
COPY src/ src/
# Les tests sont déjà joués par la CI (jobs « Tests ») : on ne les rejoue pas à la construction de l image.
# L'image de base fournit déjà Maven : on ne passe pas par le wrapper, qui retélécharge Maven à chaque construction
# (échecs ponctuels de téléchargement observés en CI).
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app

# Le service s'exécute avec un compte sans privilèges, pas en root.
RUN groupadd --system app && useradd --system --gid app --no-create-home app

COPY --from=build /workspace/target/notification-service-0.0.1-SNAPSHOT.jar app.jar

USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
