# Same as <java.version> in pom.xml
ARG JAVA_VERSION=21

# Build stage: compile and package the Spring Boot jar
FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS build
WORKDIR /tmp
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY domain/ domain/
COPY application/ application/
COPY technical-services/ technical-services/
COPY test/ test/
RUN mvn -q -B clean package -DskipTests

# Run stage: the app reads ui/ and technical-services/config/*.properties from its working directory,
# so they are copied next to the jar with the same layout as the repository root
FROM eclipse-temurin:${JAVA_VERSION}-jre
WORKDIR /app
COPY --from=build /tmp/target/githungry-0.0.1-SNAPSHOT.jar app.jar
COPY ui/ ui/
COPY technical-services/config/seed.properties technical-services/config/pricing.properties technical-services/config/

EXPOSE 8080
# application.properties binds to 0.0.0.0 by default
ENTRYPOINT ["java", "-jar", "app.jar"]
