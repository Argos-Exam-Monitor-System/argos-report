# syntax=docker/dockerfile:1
# Imagem do Serviço de Relatórios. O Compose de produção do argos-infra constrói esta imagem
# no servidor, a partir da tag do deploy (INF-I4, INF-I8, SPEC-012 do argos-infra).
# Pressupõe a aplicação Spring Boot da T48, com o spring-boot-maven-plugin no pom.xml.

FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace
COPY . .
# Testes, Spotless, Checkstyle e JaCoCo já rodam no CI deste repositório; aqui só empacota o jar.
# O jar é aberto em camadas para que uma versão nova reaproveite a camada das dependências.
RUN --mount=type=cache,target=/root/.m2 \
    sh ./mvnw -B -q -DskipTests -Dspotless.check.skip=true -Dcheckstyle.skip=true -Djacoco.skip=true package \
    && cp target/argos-report-*.jar /workspace/app.jar \
    && java -Djarmode=tools -jar /workspace/app.jar extract --layers --launcher --destination /workspace/extracted

FROM eclipse-temurin:21-jre-noble
# Fontes para o JasperReports gerar PDF; o fontconfig já vem na imagem do Temurin.
RUN apt-get update \
    && apt-get install -y --no-install-recommends fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system argos \
    && useradd --system --gid argos --home-dir /app --shell /usr/sbin/nologin argos
WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER argos
# Sem porta publicada: o serviço consome a fila e escala com deploy.replicas (INF-I7).
# O heap acompanha o limite de memória do contêiner definido no Compose.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
