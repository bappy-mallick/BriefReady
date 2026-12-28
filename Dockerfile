# Stage 1: Build the JAR with Maven & JDK 25
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app

# Cache dependencies first for faster rebuilds
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Copy source and build the jar
COPY src ./src
RUN mvn clean package -DskipTests

# Stage 2: Run with lightweight JRE 25
FROM eclipse-temurin:25-jre
WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

# Render injects the PORT environment variable automatically
ENTRYPOINT ["java", "-Dserver.port=${PORT:8080}", "-jar", "app.jar"]