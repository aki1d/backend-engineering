# syntax=docker/dockerfile:1

# ---- Build stage: compile and package with the Maven wrapper --------------------------------
FROM eclipse-temurin:21-jdk AS build
# Without unzip, mvnw downloads the .tar.gz distribution, which does not match the pinned
# SHA-256 of the .zip in .mvn/wrapper/maven-wrapper.properties.
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
# Dependencies change less often than sources; copying the POM first keeps this layer cached.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline
COPY config config
COPY src src
RUN ./mvnw -B -q package -DskipTests -Dspotless.check.skip=true -Dcheckstyle.skip -Dspotbugs.skip \
 && java -Djarmode=tools -jar target/backend-engineering-*.jar extract --layers --launcher --destination extracted

# ---- Runtime stage: JRE only, non-root, layered for small incremental pulls ----------------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
RUN mkdir -p /app/data/files && chown -R app:app /app/data
USER app
EXPOSE 8080
# Size the heap from the container's memory limit instead of the host's RAM.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=10 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
