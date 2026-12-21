ARG IMAGE_REGISTRY_PREFIX=""
FROM ${IMAGE_REGISTRY_PREFIX}maven:3.9-eclipse-temurin-21 AS build

ARG USE_MAVEN_MIRROR="false"
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
COPY maven-settings.xml /tmp/maven-settings.xml
RUN if [ "$USE_MAVEN_MIRROR" = "true" ]; then \
        mvn -q -s /tmp/maven-settings.xml -DskipTests package; \
    else \
        mvn -q -DskipTests package; \
    fi \
    && find target -maxdepth 1 -type f -name '*.jar' ! -name '*.original' -print -quit \
      | xargs -r -I{} cp '{}' /workspace/app.jar

FROM ${IMAGE_REGISTRY_PREFIX}eclipse-temurin:21-jre

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 whartonto \
    && useradd --system --uid 10001 --gid 10001 --home-dir /app --shell /usr/sbin/nologin whartonto \
    && mkdir -p /app/drivers \
    && chown -R whartonto:whartonto /app

WORKDIR /app
COPY --from=build --chown=whartonto:whartonto /workspace/app.jar /app/app.jar
ENV LOADER_PATH=/app/drivers
USER whartonto
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
