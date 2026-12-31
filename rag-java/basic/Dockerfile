# Build stage: compile the jar and split it into Spring Boot layers.
FROM eclipse-temurin:27-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --no-daemon --quiet dependencies > /dev/null
COPY src ./src
RUN ./gradlew --no-daemon --quiet bootJar -x test \
 && java -Djarmode=tools -jar build/libs/reasoncode-rag-0.1.0.jar extract --layers --launcher --destination /workspace/extracted

# Runtime stage: JRE only, non-root, no build tools, no secrets (keys come from the environment at run time).
FROM eclipse-temurin:27-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/extracted/dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/application/ ./
COPY --chown=10001:10001 data/corpus /app/data/corpus

ENV SPRING_PROFILES_ACTIVE=container
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
