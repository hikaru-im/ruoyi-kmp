FROM eclipse-temurin:21-jdk AS builder

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /workspace
COPY . .
RUN ./kotlin package -m server -f executable-jar

FROM eclipse-temurin:21-jre

WORKDIR /app
COPY --from=builder /workspace/build/tasks/_server_executableJarJvm/server-jvm-executable.jar app.jar

ENV TZ=Asia/Shanghai
ENV JAVA_OPTS="-Xms512m -Xmx512m -Djava.security.egd=file:/dev/./urandom"
ENV ARGS=""

EXPOSE 48080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar $ARGS"]
