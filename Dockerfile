FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src src
RUN mvn -B -DskipTests -Dspotless.check.skip package

FROM eclipse-temurin:21.0.9_10-jre-noble
RUN useradd --system --uid 10001 --create-home tomato
WORKDIR /app
COPY --from=build /workspace/target/tomato-1.0.0.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75","-XX:+ExitOnOutOfMemoryError","-jar","app.jar"]
