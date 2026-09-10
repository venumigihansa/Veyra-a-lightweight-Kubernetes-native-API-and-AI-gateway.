FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY gateway/pom.xml gateway/pom.xml
COPY control-plane/pom.xml control-plane/pom.xml
COPY services/orders-service/pom.xml services/orders-service/pom.xml
COPY services/products-service/pom.xml services/products-service/pom.xml
COPY gateway-core gateway-core
COPY kubernetes-support kubernetes-support
COPY controller controller
RUN ./mvnw -pl controller -am -DskipTests package

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
COPY --from=build /workspace/controller/target/controller-*.jar app.jar
USER 10001:10001
EXPOSE 9443
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
