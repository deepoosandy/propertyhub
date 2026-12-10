# PropertyHub backend image (ADR-012). Built on the VPS by infra/scripts/deploy.sh:
#   docker compose -f infra/docker-compose.prod.yml --env-file infra/.env.prod build backend

# ---- build: JDK 25 + Maven wrapper -------------------------------------------------------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
# The pom requires a JDK 25 toolchain (maven-toolchains-plugin); point it at this image's JDK.
RUN mkdir -p /root/.m2 && printf '%s\n' \
  '<toolchains><toolchain><type>jdk</type><provides><version>25</version></provides>' \
  '<configuration><jdkHome>/opt/java/openjdk</jdkHome></configuration></toolchain></toolchains>' \
  > /root/.m2/toolchains.xml
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B -DskipTests -Dspotless.check.skip=true -Djacoco.skip=true package \
 && cp target/propertyhub-backend-*.jar /src/app.jar

# ---- runtime: JRE 25, non-root -----------------------------------------------------------
FROM eclipse-temurin:25-jre
# curl for the HEALTHCHECK only.
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --home-dir /app --shell /usr/sbin/nologin app \
 && mkdir -p /app/data/media \
 && chown -R app:app /app
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar /app/app.jar
USER app
ENV TZ=UTC \
    MEDIA_STORAGE_ROOT=/app/data/media \
    JAVA_OPTS="-Xms256m -Xmx1g -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC"
EXPOSE 8080
# Actuator health is reachable only inside the Docker network; Nginx never proxies /actuator.
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
