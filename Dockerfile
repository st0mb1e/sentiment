FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src/ src/
RUN mvn --batch-mode --no-transfer-progress package

FROM bellsoft/liberica-runtime-container:jdk-all-21-musl AS java-runtime
RUN jlink --add-modules java.se,jdk.crypto.ec,jdk.management,jdk.unsupported \
    --vm=client --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output /opt/java

FROM bellsoft/alpaquita-linux-base:musl
WORKDIR /app
COPY --from=java-runtime /opt/java /opt/java
COPY --from=build /build/target/sentiment.jar app.jar
EXPOSE 8080
ENTRYPOINT ["/opt/java/bin/java", "-jar", "app.jar"]
