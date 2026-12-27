# Maven preinstalled rather than eclipse-temurin:21-jdk plus ./mvnw. The
# wrapper is distributionType=only-script, so every build fetched a Maven
# distribution from repo.maven.apache.org, and that fetch failed the deploy on
# 2026-12-01 after succeeding five times the same hour:
#
#   wget: Failed to fetch .../apache-maven-3.10.2-bin.tar.gz
#
# A rerun went green, so it was rate limiting rather than a missing artifact.
# A deploy that can fail because a CDN throttles you is the problem, not the
# throttle. The tag matches .mvn/wrapper, so a local ./mvnw build and this
# image run the same Maven on the same JDK.
FROM maven:3.10.3-eclipse-temurin-21 AS build
WORKDIR /src

# The libraries, in a layer that only changes when pom.xml does. This is the
# real build with no source to compile, so it fetches the 230 jars that build
# needs. dependency:go-offline fetches 563.
COPY pom.xml .
RUN mvn -B -ntp -q package -DskipTests -Dspring-boot.repackage.skip

# -o fails the build if the layer above ever misses a library, rather than
# going back to Maven Central for it.
COPY src ./src
RUN mvn -B -ntp -q -o package -DskipTests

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
