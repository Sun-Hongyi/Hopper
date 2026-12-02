# ① build the React page (runs natively on the build machine: the output works on any chip)
FROM --platform=$BUILDPLATFORM node:22-slim AS frontend
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# ② build the Spring Boot jar, with the React page inside it (also chip-independent)
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS backend
WORKDIR /build
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon > /dev/null
COPY src src
COPY --from=frontend /frontend/dist src/main/resources/static
RUN ./gradlew bootJar --no-daemon

# ③ run it: Java runtime + jar + embedding model (built for the target chip)
FROM eclipse-temurin:25-jre
RUN useradd --create-home hopper
WORKDIR /app
ADD https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/main/onnx/model.onnx models/all-MiniLM-L6-v2/model.onnx
ADD https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/main/tokenizer.json models/all-MiniLM-L6-v2/tokenizer.json
COPY --from=backend /build/build/libs/hopper.jar app.jar
RUN mkdir -p data/collections && chown -R hopper /app
USER hopper
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
