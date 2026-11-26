FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
COPY src/ src/
RUN chmod +x mvnw && ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/accesible-0.1.0-SNAPSHOT.jar app.jar
COPY ops/start-render.sh /app/start-render.sh
USER 10001:1000
ENTRYPOINT ["/bin/sh", "/app/start-render.sh"]
