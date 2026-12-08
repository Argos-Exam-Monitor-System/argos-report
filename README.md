# ARGOS Report

Microsserviço de geração assíncrona de relatórios PDF do ARGOS.

A base Maven inclui os PDFs geral e individual da T48, com JasperReports 7,
integração HTTP/S3/RabbitMQ e dados sintéticos. O consumidor fica desativado
por padrão e pode ser ligado com `ARGOS_REPORT_CONSUMER_ENABLED=true`.
Sua inicialização e o cenário RPT-009 foram validados no Compose com backend,
RabbitMQ e MinIO reais; a carga de escala da T39 continua fora deste repositório.

A fonte de verdade dos contratos e das decisões do projeto está em
[argos-infra/docs/project](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project)
e vale sobre qualquer documento deste repositório, issue ou cópia no Drive
(`0312-Q15`); ela substitui o Planejamento do argos-report do Drive. Antes de
implementar, leia o
[registro de decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md),
os [contratos comuns](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/contratos/README.md)
e o [glossário](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/glossario.md).

## Requisitos

- JDK 21 (validado com 21.0.12).
- PowerShell no Windows ou shell no Linux/macOS.
- Acesso à internet no primeiro uso para baixar o Maven e as dependências.

O Maven Wrapper utiliza Maven 3.9.11; não é necessário instalar Maven separadamente.
O projeto usa Java 21, UTF-8 e o parent Spring Boot 4.1.2.

## Validação

No PowerShell, na raiz do repositório:

```powershell
javac -version
.\mvnw.cmd -version
.\mvnw.cmd spotless:check
.\mvnw.cmd checkstyle:check
.\mvnw.cmd clean verify
```

No Linux ou macOS:

```sh
javac -version
./mvnw -version
./mvnw spotless:check
./mvnw checkstyle:check
./mvnw clean verify
```

O build executa Enforcer, Spotless e Checkstyle na fase `validate`.
Enforcer exige Java 21 e Maven 3.9.x. Spotless usa Google Java Format
e remove imports não utilizados; Checkstyle também verifica fontes de teste.
Os testes geram e verificam os PDFs geral e individual com dados sintéticos.

## Integração contínua e cobertura

O workflow `CI` executa o job `verify` em PRs para `develop` e `main`,
inclusive de documentação, e em pushes nessas branches. Usa Temurin 21
e `./mvnw -B clean verify`, incluindo as verificações de estilo existentes.

JaCoCo 0.8.16 prepara o agente em `initialize` e gera os relatórios em
`verify`: `target/site/jacoco/index.html` e `target/site/jacoco/jacoco.xml`.
Os dados de execução ficam em `target/jacoco.exec`. Sem fontes e testes,
o build pode passar sem gerar cobertura; isso não comprova execução de testes.
Não há limite mínimo de cobertura nesta etapa.

A T03 (PR #6) deve ser integrada antes da T40. Após validar o check real
no Actions e integrar o workflow, acrescentá-lo às proteções de `develop`
e `main`, preservando as demais regras. Para `main`, confirmar primeiro
uma execução no PR de promoção contendo a base Maven e o workflow.

## Contribuição

Siga o Git Flow da equipe, com branches no formato `tipo/descricao-curta`
e commits com os prefixos `feat`, `fix`, `refactor`, `chore`, `docs` ou `test`.

Abra PR para `develop`, com título no formato
`[Tipo] Verbo no infinitivo + contexto` e aprovação de outro colaborador.
`main` e `develop` são protegidas contra push direto e force-push.

Na preparação do commit inicial, registre `mvnw` com modo executável
`100755` no índice (`git update-index --chmod=+x mvnw`, após adicioná-lo).
Preserve os finais de linha LF desse script.

## Escopo inicial

A T03-report (#2) estabelece a fundação Maven do repositório.
Código de aplicação e integrações pertencem às próximas issues.
O workflow e o JaCoCo são implementados na T40-report (#3); a conclusão
depende também da validação no Actions e do check obrigatório nas proteções.

## PDF geral local — T48, etapa 1

Na raiz, com JDK 21, execute no PowerShell:

```powershell
.\mvnw.cmd "-Dtest=GeneralReportRendererTest" test
Invoke-Item .\target\reports\general-report-synthetic.pdf
# Validação completa, incluindo estilo, testes e cobertura:
.\mvnw.cmd clean verify
```

O teste grava o PDF em `target/reports/general-report-synthetic.pdf` e
prévias `general-report-page-1.png`, `general-report-page-2.png` no mesmo
diretório. O `clean verify` remove e recria esses artefatos; eles são ignorados
pelo Git. Não é necessário iniciar Spring Boot, API, RabbitMQ ou MinIO
manualmente; os testes de integração do verify usam Testcontainers.

A massa está em `src/test/resources/fixtures/general/session-report-data.json`.
Ela segue `SessionReportData` da T51: `session`, `participants[]` e `alerts[]`,
com UUIDs, snake_case e datas ISO-8601 UTC. Há três participações: Ana e Bruno
com alertas, Carla sem alerta. Os campos opcionais omitidos aparecem como
“Não informado”; alertas sem imagem mostram “Sem evidência disponível”.

`ReportFixture`, em `src/test`, desserializa o JSON e resolve cada
`evidence.storage_key` dentro de `fixtures/general/evidence/`.
O JPEG sintético de 960 × 540 tem SHA-256
`27c968ebb829ad7242dff85c344c993a16a8181a0bfb4c10ed8e2d1caecb498d`.
O carregador confere hash e JPEG antes de entregar as imagens ao renderizador.
Uma evidência disponível sem arquivo é erro, não ausência normal de evidência.

`GeneralReportRenderer` recebe DTOs e um mapa de imagens por storage_key;
não carrega JSON nem arquivos de evidência. Valida os alertas por
`participation_id` e confere `participant_id`. Converte os dados em parâmetros
e linhas para `JRMapCollectionDataSource`, carrega
`/reports/general-report.jasper` do classpath, preenche o relatório e retorna
os bytes PDF. O modelo é compilado pelo Maven antes da execução dos testes.

O layout inicial é A4, com resumo da sessão, tabela de participantes,
alertas e imagens proporcionais. Todos os horários são UTC. O exemplo atual
tem duas páginas; conferir legibilidade, associação das imagens e paginação
antes de aprovar o layout definitivo.

Dependências: módulos JasperReports 7.0.8 (núcleo, PDF e fontes),
Jackson 2 gerenciado pelo parent (também necessário ao Jasper);
JavaTimeModule lê datas das massas e das mensagens; JUnit Jupiter e
PDFBox 3.0.6 são usados nos testes. PDFBox também conta as páginas antes
do upload pelo adaptador S3.
As fontes DejaVu Sans são fornecidas pelo módulo de fontes do Jasper.

Esta é evidência parcial de conteúdo para CT-086 com dados sintéticos.
CT-063 e RPT-001 continuam pendentes do fluxo assíncrono integrado.
As integrações e a massa de 50 participantes pertencem às etapas seguintes.

## PDF individual local — evidência sintética de CT-087

Na raiz do projeto, no PowerShell:

```powershell
.\mvnw.cmd "-Dtest=IndividualReportRendererTest" test
Invoke-Item .\target\reports\individual-report-synthetic.pdf
.\mvnw.cmd clean verify
```

O resultado fica em `target/reports/individual-report-synthetic.pdf`, com
prévias `individual-report-page-1.png` e `individual-report-page-2.png`.
A massa `src/test/resources/fixtures/individual/participant-report-data.json`
segue ParticipantReportData da T51: session, participant, alerts e timeline.
Reutiliza o JPEG sintético da massa geral, pela mesma storage_key e SHA-256.
Todo o carregamento permanece em src/test.

O individual mostra somente Ana, com LAB-1 até 13:30 UTC e LAB-4 a partir de
13:35 UTC, dois eventos comuns e um alerta com imagem. O renderizador recebe
o UUID da participação solicitada, os dados e as imagens resolvidas; ordena
eventos por occurred_at (event_id desempata), computadores por joined_at e
confere os vínculos de alertas, eventos e evidências antes de gerar o PDF.

ReportFormatting compartilha resumo da sessão, tratamento dos opcionais e
horários UTC com o geral. O modelo individual mantém A4, DejaVu Sans e
imagens proporcionais. O renderizador individual carrega
`/reports/individual-report.jasper` do classpath, compilado no ciclo Maven.

O contrato TimelineEntry não contém participation_id: os eventos comuns
pertencem à participação identificada pela resposta individual da T51.
A futura integração deve garantir esse recorte na API; o renderizador
valida a identidade da resposta e os vínculos disponíveis no contrato.
CT-087 tem evidência sintética parcial; CT-064 e RPT-002 continuam pendentes
do fluxo integrado.

## Compilação dos modelos — R5

O plugin oficial `net.sf.jasperreports:jasperreports-maven-plugin` usa a
mesma propriedade `jasperreports.version` da biblioteca (7.0.8).
O goal `compile` roda em `process-classes`, lendo
`src/main/resources/reports/` e gerando:

- `target/classes/reports/general-report.jasper`
- `target/classes/reports/individual-report.jasper`

Ambos são incluídos em `target/argos-report-0.0.1-SNAPSHOT.jar`, sob
`reports/`. Os JRXML permanecem como fontes no repositório e são excluídos
dos recursos empacotados. Os renderizadores usam `JRLoader`; não compilam
modelos durante a geração dos PDFs. O compilador JDT fica nas dependências
do plugin, sem dependência direta de compilador na aplicação.

Execute `.\mvnw.cmd -B -ntp clean verify` para compilar os modelos, gerar os
dois PDFs sintéticos nos testes e empacotar o JAR. Um JRXML inválido falha em
`process-classes`, inclusive com `-Dmaven.test.skip=true`.
Ao executar testes diretamente pela IDE, rode antes
`.\mvnw.cmd -B -ntp process-classes` para atualizar os modelos compilados.

## Transporte RabbitMQ — T48

O transporte usa Spring AMQP, ack manual, prefetch 1, mensagens JSON
persistentes e publisher confirms com mandatory/returns. Consome
`api.relatorios.gerar` e publica em `argos.relatorios`, chave
`api.relatorios.concluidos`. O serviço não declara exchanges, filas ou bindings.

`ReportRabbitTransport.container(...)` constrói um container sem auto-start.
`ReportConsumerConfiguration` cria o consumidor somente quando
`ARGOS_REPORT_CONSUMER_ENABLED=true`; nessa configuração,
`DefaultReportProcessor` conecta o cliente HTTP, os renderizadores, o S3 e o
fluxo de reserva por `report_id`. A composição de teste também exercita o
transporte e a persistência sem habilitar o consumidor da aplicação.

O processador deve retornar somente após persistir o PDF. O consumidor
publica processing, processa/persiste, publica ready e só então envia ack.
Falhas usam x-delivery-count (ausente = 0), espera real de 5 s ou 15 s antes
do nack com requeue; na entrega de valor 2 publica failed antes do nack.
O broker encaminha à DLQ pelo limite da fila quorum. Não há republicação
na fila de entrada. No fluxo com reserva, a entrega de valor 2 também
publica failed quando a falha ocorre antes de a finalização começar (issue
#13). Se a falha ocorre antes da reserva (no HEAD que a antecede ou na
aquisição), o failed sai sem o header `receipt`. Com a reserva concedida e
antes do `start` da finalização, o serviço pede a conclusão failed à API e a
publica com o recibo. Se a resposta se perder, repete o pedido uma vez com a
mesma concessão e, se preciso, consulta a reserva por uma aquisição: com a
conclusão gravada, publica o failed com esse recibo; sem ela, publica o
failed sem `receipt`. Com a concessão perdida, volta à aquisição em vez de
publicar failed, porque outra instância pode estar gerando. A API aceita
failed sem recibo só enquanto a reserva não começou a finalizar e não tem
recibo (`022-P-02`). Depois do `start`, nenhum failed é publicado: a
finalização registrada fica para a retomada da `0612-reservas`.

**Pendência antes da ativação:** se failed não for confirmado na última
entrega, o consumidor registra uma mensagem fixa e devolve a entrega com
nack. Ela pode ir à DLQ sem atualizar a API. Um timeout também é ambíguo:
o broker pode ter aceitado a mensagem. É necessário validar uma estratégia
de recuperação antes de ligar o consumidor real; este passo não a resolve.
Payload inválido, sem identidade contratual confiável, é rejeitado para a DLQ.

Para validar, é necessário Docker com contêineres Linux:

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=TransportUnitTest,RabbitTransportTest"
.\mvnw.cmd -B -ntp clean verify
```

RabbitTransportTest usa Testcontainers com
`rabbitmq:3.13.7-management-alpine`, mesma versão do Compose da Infra.
Importa a cópia versionada de definitions.json em src/test/resources/rabbitmq
e provisiona as três identidades com as permissões de provision.sh da T08.
Senhas são sintéticas, geradas por execução. O teste não usa o Compose local,
não reaproveita volumes e não ignora integração silenciosamente se Docker
estiver indisponível. Dois cenários exercitam esperas reais, somando pelo
menos 40 segundos. Confirmação negativa e timeout são injetados nos testes
unitários; publicação não roteada também é exercitada no broker real.

## Armazenamento S3 — T48

`S3ReportStorage` usa AWS SDK S3 v2 para ler JPEGs de `argos-evidence`
pela `evidence.storage_key` e gravar os PDFs em `argos-relatorios`, na chave
`relatorios/{session_id}/{report_id}.pdf`. Confere SHA-256 e decodificação
dos JPEGs disponíveis antes de entregar as imagens aos renderizadores.
Um objeto declarado disponível que esteja ausente causa falha.

O upload usa `application/pdf`. O adaptador calcula o SHA-256 dos bytes,
conta as páginas com PDFBox e grava esses valores nos metadados `sha256`
e `pages`. Retorna `StoredReport` somente depois do PutObject completar.
Não usa ETag como SHA-256 nem consulta o PDF com a credencial de Relatórios.

`S3StorageConfiguration.openFromEnvironment()` abre o adaptador, que deve
ser fechado com try-with-resources. A configuração obrigatória é externa:

| Variável | Uso |
| --- | --- |
| `MINIO_ENDPOINT` | Endpoint HTTP/HTTPS da API S3, acessível pelo serviço |
| `MINIO_REGION` | Região de assinatura, por exemplo `us-east-1` no ambiente local |
| `MINIO_EVIDENCE_BUCKET` | `argos-evidence`, conforme a política T08 |
| `MINIO_REPORTS_BUCKET` | `argos-relatorios`, conforme a política T08 |
| `MINIO_RELATORIOS_ACCESS_KEY` | Identidade dedicada de Relatórios |
| `MINIO_RELATORIOS_SECRET_KEY` | Segredo dessa identidade, injetado externamente |

O cliente usa path-style e limites de 30 s por chamada e 10 s por tentativa.
Não recorre à identidade root nem às credenciais AWS da máquina.
Os beans de armazenamento e o consumidor da aplicação são criados somente
quando `ARGOS_REPORT_CONSUMER_ENABLED=true`.

Para testar, com Docker Linux disponível e o Docker CLI com BuildKit no PATH
(CLI e Testcontainers devem apontar para o mesmo engine):

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=MinioStorageTest"
.\mvnw.cmd -B -ntp clean verify
```

O helper MinioTestImages prepara as imagens pelo Docker CLI/BuildKit a partir
da cópia do Dockerfile da Infra; Testcontainers inicia e encerra os containers,
com MinIO `RELEASE.2025-09-06T17-38-46Z` e mc
`RELEASE.2024-10-29T15-34-59Z`. O primeiro build pode levar vários minutos
e requer acesso às fontes e dependências Go; os seguintes usam o cache
Docker. Cada build tem limite de 15 minutos e log em
`target/minio/build-server.log` ou `target/minio/build-client.log`.
A cópia de provision.sh configura buckets, Object Lock e lifecycle,
e anexa as políticas T08 sem ampliá-las. Containers e rede são isolados e
removidos ao final; as imagens de teste ficam em cache. Não são usados
os volumes, os arquivos .env ou as credenciais do Compose local.

A identidade de provisionamento, gerada apenas no teste, semeia o JPEG e
confere os objetos gravados. O adaptador usa exclusivamente a identidade
de Relatórios. Os PDFs baixados após o upload ficam em:

- `target/reports/general-report-minio.pdf`
- `target/reports/individual-report-minio.pdf`

Os arquivos `.txt` de mesmo nome registram bucket, chave, SHA-256 e páginas.
Os testes verificam os dois PDFs, imagem, conteúdo, hash, páginas, JPEG
ausente, hash divergente e recusas de acesso. Docker indisponível faz os
testes falharem; não há descarte silencioso da integração.

**Pendências da integração:** a política permite ler evidências e gravar
em `relatorios/*`, mas impede HEAD/GET/listagem dos PDFs. A consulta do PDF
existente e a recuperação de seus metadados dependem de um caminho
autorizado a definir com a Infra. Coordenação entre instâncias e recuperação
de `failed` não confirmado também permanecem pendentes. Uma escrita
repetida pode criar outra versão; este adaptador não garante idempotência.

## Cliente HTTP T51 — T48

`ReportDataClient` usa RestClient para os GETs internos:

- `sessionReport(sessionId)`: `/api/v1/internal/sessions/{id}/report-data`.
- `participantReport(sessionId, participationId)`:
  `/api/v1/internal/sessions/{id}/participations/{participationId}/report-data`.

Retorna os DTOs existentes SessionReportData e ParticipantReportData.
Valida os campos obrigatórios, tipos, estados, sessão solicitada,
participação solicitada e vínculos dos alertas antes de devolver os dados.
Campos opcionais podem estar ausentes; campos adicionais são tolerados.

`ReportApiConfiguration.openFromEnvironment()` cria o cliente, que deve
ser fechado com try-with-resources. Todas as variáveis são obrigatórias:

| Variável | Uso |
| --- | --- |
| `REPORT_API_BASE_URL` | Origem HTTP/HTTPS do backend, sem caminho, query, fragmento ou credenciais |
| `REPORT_API_KEY` | API key dedicada do Report, fornecida externamente |
| `REPORT_API_CONNECT_TIMEOUT_MS` | Timeout positivo de conexão e de espera por conexão do pool |
| `REPORT_API_READ_TIMEOUT_MS` | Timeout positivo de resposta/leitura, inclusive durante o corpo |

A chave é aplicada em `X-API-Key` somente nos GETs internos desse cliente.
O cliente não aceita URLs por chamada nem segue redirecionamentos. Não
registra corpos ou cabeçalhos; as exceções contêm somente categoria e
status HTTP, sem corpo, chave ou causa bruta de HTTP/Jackson. A API key
também fica fora do toString da configuração. Na integração, mantenha
desabilitado o logging de wire/headers do transporte HTTP.

`ReportDataException.kind()` distingue:

| Categoria | Situações |
| --- | --- |
| `TRANSIENT` | Erro de transporte, timeout, HTTP 408/429 ou 5xx |
| `AUTHORIZATION` | HTTP 401/403 |
| `NOT_FOUND` | HTTP 404 |
| `CONTRACT` | JSON/estrutura/tipos/IDs incompatíveis, MIME inesperado, redirecionamento ou outro status não previsto |

Não há retry HTTP automático. A classificação permite diagnosticar a
falha; não antecipa ack/DLQ nem altera as três entregas e esperas de 5/15 s
controladas pelo RabbitMQ. O consumidor continua sem ativação automática.

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=ReportDataClientTest"
.\mvnw.cmd -B -ntp clean verify
```

ReportDataClientTest usa HttpServer do JDK em loopback e porta aleatória,
com chave sintética e os JSONs existentes. Verifica rotas, cabeçalho,
mapeamento completo, IDs, falhas, timeouts nos cabeçalhos e no corpo,
ausência de retries/redirecionamentos e exceções sem dados sensíveis.
Esse teste não precisa do backend implantado; o verify completo também
executa os testes RabbitMQ e MinIO e requer Docker.

A autenticação, os dados e as respostas de erro da T51 real ainda precisam
ser validados no Compose. A ligação do cliente ao fluxo completo é
exercitada apenas na configuração de teste descrita a seguir.

## Processador e fluxo integrado de teste — T48

`DefaultReportProcessor` implementa `ReportProcessor`: para general consulta
os dados da sessão, resolve as evidências dos alertas e usa o modelo geral;
para individual consulta a participação, resolve as evidências da timeline
e usa o modelo individual. Os dois modelos vêm do classpath já compilados.
O retorno só ocorre após gravar o PDF em S3. Os clientes HTTP/S3 são
fornecidos ao processador e fechados pelo responsável por seu ciclo de vida.

O consumidor existente publica processing antes de invocar o processador,
publica ready com os metadados retornados e confirma a entrega. O processador
não publica estados nem faz ack. Registra as métricas de falha e propaga
erros de HTTP, imagem, renderização ou upload ao consumidor.

| Estado da evidência | Tratamento |
| --- | --- |
| `received`, `received_late` | Buscar o JPEG pela storage_key e conferir hash; objeto ausente causa falha |
| `pending` | Arquivo ainda não recebido; gerar sem imagem |
| `not_received` | Prazo encerrado sem recebimento; gerar sem imagem |
| `inconsistent` | Hash declarado divergente; não incluir a imagem |

O layout existente é preservado: no geral aparece “Sem evidência disponível”
quando não há imagem; no individual aparece o estado da evidência quando
há referência. Ausência de objeto para received/received_late não é tratada
como evidência pendente.

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=ReportFlowTest"
.\mvnw.cmd -B -ntp clean verify
```

ReportFlowTest liga o consumidor ao processador exclusivamente nos testes,
com RabbitMQ/MinIO reais em Testcontainers, topologia e permissões T08,
e HttpServer local devolvendo JSON T51. Requer os mesmos pré-requisitos
Docker CLI/BuildKit dos testes de armazenamento. Não usa o Compose local.

Os testes bloqueiam a resposta HTTP para conferir processing e ausência de
PDF antes da geração. Depois comparam ready com o objeto persistido: ID,
chave, SHA-256, páginas, MIME, texto e imagens. Exercitam os cinco estados
da evidência nos dois tipos de relatório e verificam três entregas,
failed e DLQ sem ready quando um JPEG recebido está ausente.

As cópias dos objetos gerados com imagem ficam em:

- `target/reports/general-flow-received.pdf`
- `target/reports/individual-flow-received.pdf`
- `target/reports/general-flow-received_late.pdf`
- `target/reports/individual-flow-received_late.pdf`

Os arquivos `*-ready.json` ao lado dos PDFs contêm a mensagem efetivamente
recebida. `target/flow/*-missing.txt` registra os casos de objeto ausente.
Containers e objetos de teste são descartados ao final; os artefatos locais
são recriados a cada clean verify.

O consumidor permanece desativado por padrão. A configuração de produção
usa reserva por `report_id` e armazenamento temporário/definitivo; os testes
de integração e o cenário no Compose validam reentrega, concorrência,
inicialização do JAR e recuperação de pedidos após a retomada do serviço.

## Circuitos e métricas — T48

ReportDataClient e S3ReportStorage usam circuit breakers Resilience4j 2.3.0
independentes (`report-api` e `report-minio`). O circuito do MinIO é comum
a GET de JPEG e PUT de PDF. Os clientes devem ser compartilhados na instância;
não os recrie a cada pedido, pois isso descartaria o histórico do circuito.
Os construtores adicionais permitem fornecer os circuitos explicitamente.

Configuração inicial: janela das últimas 10 chamadas, mínimo de 5 chamadas,
limiar de 50% de falhas, 30 s aberto e 2 chamadas de prova em half-open.
A primeira chamada após os 30 s inicia a prova; não há thread de sondagem.
ReportCircuits aceita CircuitBreakerConfig para ajustar essa política.
Falhas ignoradas não contam como sucesso nem como falha do circuito.

- API: contam transporte/timeout e HTTP 408/429/5xx. Autorização, 404 e
  contrato inválido são propagados sem contribuir para a abertura.
- MinIO: contam timeout do SDK, falha de I/O de transporte e HTTP 408/429/5xx.
  Autorização, objeto ausente e demais erros não abrem o circuito. Validação
  de JPEG/hash/PDF ocorre fora da operação de rede protegida.
- Circuito aberto rejeita a operação com CallNotPermittedException, que
  chega ao consumidor. Não há fallback, Retry ou TimeLimiter. Os timeouts
  HTTP externos e os limites S3 de 30 s por chamada/10 s por tentativa
  permanecem. O SDK S3 usa maxAttempts=1; o HTTP segue sem retries.
  Continuam valendo as três entregas do broker e as esperas de 5/15 s.

ReportApplication inicia somente a aplicação web e a observabilidade:

```powershell
.\mvnw.cmd -B -ntp org.springframework.boot:spring-boot-maven-plugin:4.1.2:run
Invoke-WebRequest http://localhost:8080/actuator/prometheus
```

O consumidor permanece desativado por padrão; com a variável de ativação,
a aplicação cria o bean/listener de geração. Actuator expõe health e
prometheus; porta/endereço e exposição podem ser configurados pelas
propriedades externas padrão do Spring Boot. O bean
ReportMetrics usa o MeterRegistry da aplicação. Na composição de teste,
esse bean é fornecido ao processador; o construtor de dois argumentos
continua disponível usando o registro global Micrometer.

| Nomes no Prometheus | Registro |
| --- | --- |
| `argos_reports_generated_total` | PDF definitivo verificado e concluído pela primeira autorização `ready` da API de reserva. |
| `argos_reports_stored_total` | Operação de armazenamento concluída. |
| `argos_reports_processing_failures_total` | Falha de processamento, incluindo chamadas rejeitadas por circuito no fluxo de renderização. |
| `argos_reports_generation_seconds_count`, `_sum`, `_max`, `_bucket` | Duração monotônica desde a consulta T51 até a renderização. O sucesso é observado após a autorização de `ready`. |
| `argos_reports_pdf_size_bytes_count`, `_sum`, `_max`, `_bucket` | Bytes do PDF final verificado na primeira autorização de `ready`. |

Os rótulos são `type=general|individual` e, para duração, `outcome=success|failure`.
As séries iniciam em zero. A reentrega de uma finalização já concluída republica
o recibo e preserva os contadores. Se houver retomada com um PDF já materializado,
o worker registra a nova conclusão e o tamanho sem criar uma observação de
renderização. Uma interrupção antes da observação no processo pode deixar a
contagem operacional abaixo do total persistido.

O caminho legado de teste do processador sem reserva conserva suas medições de
armazenamento e de tentativa. Tamanho e duração ficam no Prometheus conforme a
0312-Q10. Eventos RabbitMQ preservam a estrutura anterior. O console da aplicação
usa o formato ECS do Spring Boot. O contrato de integração e os exemplos de
consultas estão no argos-infra.

ReportCircuitsTest verifica classificação, abertura/recuperação com relógio
controlado, independência, GET/PUT, timeout e ausência de retry contra HTTP
local. ReportFlowTest consulta /actuator/prometheus de uma aplicação real
após sucesso e falha com RabbitMQ/MinIO reais; compara contagens, bytes e
duração, incluindo as três tentativas por JPEG ausente. As respostas do
endpoint ficam em target/metrics/*.prom. Reproduza com:

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=ReportCircuitsTest,ReportFlowTest"
.\mvnw.cmd -B -ntp clean verify
```

## Massa reproduzível de 50 participantes — T48/T39

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=Mass50ReportTest"
```

Gera `target/fixtures/mass50/`: manifesto, SessionReportData, 50 respostas
individuais, eventos-fonte e 80 JPEGs distintos. São exatamente 50
participações encerradas, 40 com dois alertas e 10 sem alerta. Os UUIDs,
horários, chaves e hashes são determinísticos. O geral e o individual
representativo ficam em `target/reports/general-report-50.pdf` e
`target/reports/individual-report-50.pdf`.

[Guia da massa](docs/testing/mass50.md): comandos de reprodução, servidor
T51 exclusivo de teste, carga dos JPEGs com mc/políticas T08 e pendências
exatas para importar no backend real. O helper JDBC do backend ainda não
é um importador dessa massa; as rotas T51 consultadas são exemplos estáticos.
O clean verify também semeia os 80 JPEGs em MinIO real via Testcontainers e
gera os dois PDFs pelo processador usando o servidor HTTP local. O consumidor
fica desativado por padrão; a inicialização empacotada e a recuperação RPT-009
foram verificadas separadamente no Compose integrado. k6, 1/3 instâncias e
medição de escala pertencem à T39 e não são executados por esses testes.
