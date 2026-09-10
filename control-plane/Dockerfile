FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY gateway/pom.xml gateway/pom.xml
COPY control-plane/pom.xml control-plane/pom.xml
COPY controller/pom.xml controller/pom.xml
COPY gateway-core gateway-core
COPY kubernetes-support kubernetes-support
COPY services/orders-service/pom.xml services/orders-service/pom.xml
COPY services/products-service/pom.xml services/products-service/pom.xml
COPY control-plane/src control-plane/src
RUN ./mvnw -pl control-plane -am -DskipTests package

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S gateway && adduser -S -G gateway gateway
WORKDIR /app
COPY --from=build /workspace/control-plane/target/control-plane-*.jar app.jar
USER gateway
EXPOSE 8090
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75","-jar","/app/app.jar"]
