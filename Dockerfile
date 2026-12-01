# Maven preinstalled rather than eclipse-temurin:21-jdk plus ./mvnw. The
# wrapper is distributionType=only-script, so every build fetched a Maven
# distribution from repo.maven.apache.org, and that fetch failed the deploy on
# 2026-12-01 after succeeding five times the same hour:
#
#   wget: Failed to fetch .../apache-maven-3.10.2-bin.tar.gz
#
# A rerun went green, so it was rate limiting rather than a missing artifact.
# A deploy that can fail because a CDN throttles you is the problem, not the
# throttle. The tag pins 3.10.2 to match .mvn/wrapper exactly, so a local
# ./mvnw build and this image run the same Maven on the same JDK.
FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -B -ntp package -DskipTests -q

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
