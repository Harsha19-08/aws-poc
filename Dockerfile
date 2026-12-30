FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY app/pom.xml .
COPY app/src src
RUN mvn -B -q package

FROM eclipse-temurin:21-jre-alpine
RUN adduser -D -u 10001 appuser
WORKDIR /app
COPY --from=build /build/target/ticketdesk.jar app.jar
COPY frontend frontend
USER appuser
EXPOSE 8000
CMD ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
