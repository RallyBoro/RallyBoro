FROM node:24.22.3-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend ./
COPY src/main/resources/graphql /build/src/main/resources/graphql
ARG VITE_ABOUT_URL
ARG VITE_PRIVACY_URL
RUN npm run build

# CI supplies this stage as a named context containing the verified app.jar.
FROM maven:3.10.2-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml ./
COPY config/checkstyle.xml config/checkstyle.xml
COPY src src
COPY --from=frontend /build/frontend/dist frontend/dist
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -ntp -Dfrontend.skip=true -Dmaven.test.skip=true package \
    && cp target/rallyboro-*.jar /app.jar

FROM eclipse-temurin:25-jre
WORKDIR /app
RUN useradd --uid 10001 --create-home app
COPY --from=build /app.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
