# Build stage: compile the app with Maven
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# Run stage: small Java runtime with just the app
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/ggpay-1.0.0.jar app.jar
# Fits Render's free instance (512 MB memory)
ENV JAVA_OPTS="-Xmx320m -XX:+UseSerialGC"
EXPOSE 8080
CMD ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
