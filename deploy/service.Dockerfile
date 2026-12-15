FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY common common
COPY gateway gateway
COPY user-service user-service
COPY menu-service menu-service
COPY order-service order-service
COPY notification-service notification-service
ARG SERVICE
RUN mvn -B -ntp -pl "${SERVICE}" -am package -DskipTests && cp "${SERVICE}/target/${SERVICE}-1.0.0.jar" /app.jar
FROM eclipse-temurin:17-jre
WORKDIR /srv
RUN mkdir -p /srv/images && chown -R 10001:10001 /srv
COPY --from=build /app.jar /srv/app.jar
USER 10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65","-jar","/srv/app.jar"]
