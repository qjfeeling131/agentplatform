FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY app-service/pom.xml app-service/

RUN mvn -B -ntp -pl app-service -am dependency:go-offline

COPY app-service/src app-service/src

RUN mvn -B -ntp -pl app-service -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/app-service/target/app-service-1.0.0.jar app.jar
EXPOSE 8084
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
