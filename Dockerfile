FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build/backend
COPY backend/pom.xml .
COPY backend/src/main ./src/main
RUN mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build --chmod=0444 /build/backend/target/portfolio.jar ./portfolio.jar
USER 10001:10001
ENV PORT=10000
EXPOSE 10000
CMD ["java", "-Xms32m", "-Xmx224m", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/portfolio.jar"]
