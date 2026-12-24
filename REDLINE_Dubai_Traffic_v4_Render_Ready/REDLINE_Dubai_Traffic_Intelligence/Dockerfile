# Build the Spring Boot application with Java 17 and Maven
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package

# Run the packaged application with a lightweight Java 17 runtime
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENV PORT=8080
CMD ["sh", "-c", "java -Dserver.port=${PORT:-8080} -Dredline.csv.path=${REDLINE_CSV_PATH:-data/incidents.csv} -jar app.jar"]
