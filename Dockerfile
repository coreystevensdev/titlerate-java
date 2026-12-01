FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./mvnw package -DskipTests -q

# Runtime only. The build stage stays on 21-jdk so the image compiles with the
# same JDK ci.yml does, and java.version=21 keeps the bytecode at 21 either
# way; 21 bytecode runs on a 25 JVM. Dependabot proposed this in #20 and it was
# closed then, because Spring Boot 3.3.12 booted on 25 but warned that
# org.apache.tomcat.jni.Library had called java.lang.System::load, which is
# JEP 472 and slated to become an error. 3.5.16 does not warn.
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
