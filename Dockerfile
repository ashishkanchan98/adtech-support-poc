FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
ARG JAR_FILE=target/adtech-support-poc-1.0.0.jar
COPY ${JAR_FILE} app.jar
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
