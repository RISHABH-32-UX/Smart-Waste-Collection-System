# Stage 1: Build the Spring Boot JAR
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# Copy pom.xml first and download dependencies (cached layer)
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

# Copy source code and build the JAR
COPY src ./src
RUN mvn -B -DskipTests package

# Stage 2: Lightweight runtime image
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Create directory for local uploads (ephemeral on Render free tier)
RUN mkdir -p /app/var/uploads

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
