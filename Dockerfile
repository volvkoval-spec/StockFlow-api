FROM node:22.22.0-bookworm-slim AS ui
WORKDIR /ui
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ .
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-21 AS api
WORKDIR /api
COPY backend/ .
COPY demo/seed.sql src/main/resources/demo.sql
COPY --from=ui /ui/dist/ src/main/resources/static/
RUN mvn -B -ntp package

FROM eclipse-temurin:21.0.10_7-jre-jammy
COPY --from=api /api/target/stockflow.jar /stockflow.jar
USER 10001
ENTRYPOINT ["java","-jar","/stockflow.jar"]
