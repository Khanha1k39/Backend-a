# syntax=docker/dockerfile:1.7
# Generic multi-stage image for every Spring Boot service.
#   docker build --build-arg SERVICE=booking-service -t cinema/booking-service .
# Build context = repository root (needs common-lib, grpc-api and the parent pom).

############################ build ############################
FROM maven:3.10.2-eclipse-temurin-27 AS build
ARG SERVICE
WORKDIR /workspace

COPY pom.xml ./
COPY common-lib ./common-lib
COPY grpc-api ./grpc-api
COPY movie-service ./movie-service
COPY cinema-service ./cinema-service
COPY booking-service ./booking-service
COPY payment-service ./payment-service
COPY notification-service ./notification-service
COPY api-gateway ./api-gateway

# BuildKit cache mount keeps ~/.m2 between builds -> fast rebuilds (sharing=locked prevents parallel corruption)
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -ntp -pl ${SERVICE} -am package -DskipTests -Djacoco.skip=true

# Split the fat jar into layers (dependencies change rarely -> better Docker layer caching)
RUN java -Djarmode=tools -jar ${SERVICE}/target/${SERVICE}.jar extract --layers --launcher --destination /extracted

############################ runtime ############################
FROM eclipse-temurin:21-jre-alpine
ARG SERVICE
LABEL org.opencontainers.image.source="https://github.com/your-github/cinema-booking" \
      org.opencontainers.image.title="${SERVICE}"

RUN addgroup -S app && adduser -S app -G app
WORKDIR /app

COPY --from=build --chown=app:app /extracted/dependencies/ ./
COPY --from=build --chown=app:app /extracted/spring-boot-loader/ ./
COPY --from=build --chown=app:app /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /extracted/application/ ./

USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
