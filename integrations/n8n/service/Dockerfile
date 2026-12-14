FROM eclipse-temurin:27.0.1.1_4-jdk AS build
ARG MAVEN_VERSION=3.9.12
WORKDIR /build
RUN apt-get update && apt-get install -y --no-install-recommends wget ca-certificates \
    && rm -rf /var/lib/apt/lists/*
RUN wget -q "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${MAVEN_VERSION}/apache-maven-${MAVEN_VERSION}-bin.tar.gz" -O /tmp/maven.tar.gz \
    && wget -q "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${MAVEN_VERSION}/apache-maven-${MAVEN_VERSION}-bin.tar.gz.sha512" -O /tmp/maven.sha512 \
    && echo "$(cat /tmp/maven.sha512)  /tmp/maven.tar.gz" | sha512sum -c - \
    && tar -xzf /tmp/maven.tar.gz -C /opt && ln -s "/opt/apache-maven-${MAVEN_VERSION}/bin/mvn" /usr/local/bin/mvn
COPY pom.xml ./
COPY src ./src
RUN mvn -B -ntp verify

# O fast JAR usa o diretório quarkus-app inteiro, inclusive as bibliotecas ao lado do launcher.
FROM eclipse-temurin:27.0.1.1_4-jre
LABEL org.opencontainers.image.source="https://github.com/lrauseo/ai-agents-installations"
LABEL org.opencontainers.image.description="Context API da integracao n8n para agentes"
WORKDIR /app
COPY --from=build /build/target/quarkus-app/ /app/
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=50", "-XX:ActiveProcessorCount=2", "-jar", "/app/quarkus-run.jar"]
