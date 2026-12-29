FROM node:24-bookworm-slim AS frontend
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci
COPY contracts/ /contracts/
# Vue regression tests also inspect the legacy login flow in the server sources.
COPY src/main/resources/templates/login.html src/main/resources/templates/home.html /src/main/resources/templates/
COPY src/main/resources/static/journal.js /src/main/resources/static/
COPY src/main/java/com/jianzhang/journal/JournalController.java /src/main/java/com/jianzhang/journal/
COPY frontend/ ./
RUN npm test && npm run build && npm run build:demo

FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY contracts/ ./contracts/
COPY src ./src
COPY --from=frontend /frontend/dist ./frontend/dist
RUN mvn -B -ntp verify

FROM eclipse-temurin:21-jre-noble AS heif-build
RUN apt-get update && apt-get install -y --no-install-recommends gcc libc6-dev libheif-dev pkg-config && rm -rf /var/lib/apt/lists/*
COPY scripts/heif-decode.c /tmp/heif-decode.c
RUN cc -std=c11 -O2 -Wall -Wextra /tmp/heif-decode.c $(pkg-config --cflags --libs libheif) -o /tmp/jianzhang-heif-decode

FROM eclipse-temurin:21-jre-noble
RUN apt-get update && apt-get install -y --no-install-recommends libheif1 libheif-plugin-libde265 && rm -rf /var/lib/apt/lists/*
COPY --from=heif-build /tmp/jianzhang-heif-decode /usr/local/bin/jianzhang-heif-decode
RUN groupadd --gid 10001 journal && useradd --uid 10001 --gid journal --no-create-home journal && mkdir /data /app && chown journal:journal /data /app
WORKDIR /app
COPY --from=build /build/target/personal-journal-2.0.0.jar /app/app.jar
USER journal
ENV JOURNAL_PHOTO_DIR=/data/photos JOURNAL_DATA_DIR=/data JOURNAL_BIND=0.0.0.0 PORT=8080 JOURNAL_SECURE=true JAVA_TOOL_OPTIONS="-Xms64m -Xmx512m -XX:+ExitOnOutOfMemoryError"
VOLUME ["/data"]
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
