FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/target/redisx-1.0.0.jar app.jar
RUN useradd --system --uid 10001 redisx && mkdir -p /app/data && chown -R redisx:redisx /app
USER redisx
EXPOSE 8080 6380
VOLUME ["/app/data"]
ENV REDISX_DATA_FILE=/app/data/redisx-dump.json
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75.0","-jar","/app/app.jar"]
