# Build the jar with Maven, then run it on a minimal Java image with no shell.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline   # cached until pom.xml changes
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM gcr.io/distroless/java21-debian12:nonroot
COPY --from=build /src/target/notification-service-0.1.0.jar /app/notification-service.jar
# One JSON object per log line (with the X-Request-Id), for the log pipeline.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs
EXPOSE 8085
USER nonroot:nonroot
# Use up to 75% of the container's memory limit for the heap.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/notification-service.jar"]
