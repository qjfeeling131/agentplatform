FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY trade-shared/pom.xml trade-shared/
COPY app-service/pom.xml app-service/
COPY order-service/pom.xml order-service/
COPY payment-service/pom.xml payment-service/
COPY product-service/pom.xml product-service/

RUN mvn -B -ntp -pl order-service -am dependency:go-offline

COPY trade-shared/src trade-shared/src
COPY order-service/src order-service/src

RUN mvn -B -ntp -pl order-service -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/order-service/target/order-service-1.0.0.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
