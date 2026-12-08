# T48 — Gerar relatórios PDF no ARGOS Report

## Revisão visual e editorial dos PDFs

O protótipo Dashboard v2 fornece a paleta de tinta, papiro, pergaminho
e laranja queimado. Os relatórios A4 usam a marca horizontal clara
fornecida e a família Outfit local. Títulos, seções, células, legendas
e rodapés compartilham um template Jasper. O cabeçalho das páginas
seguintes identifica o relatório e a sessão. As datas usam UTC.

A tabela do geral repete as colunas na continuação e mantém participantes
sem alertas. Os alertas são agrupados pela participação. A linha do tempo
individual preserva o desempate por ID e o histórico conserva conexões
diferentes ao mesmo computador. O texto principal traduz tipos e estados
conhecidos. As referências de evento, participação e captura aparecem
em corpo reduzido para auditoria.

O aceite confere os 50 participantes e as 80 capturas vinculadas na massa
do geral, a troca de computador e a cronologia do individual, textos
longos, acentos, estados vazios, as transições de página e a incorporação
da fonte. A validação de SHA-256 e a redução R4 continuam antes da
apresentação. A comparação usa os mesmos exemplos sintéticos.

### Evidências da revisão

A referência visual foi o protótipo local Dashboard v2. A abertura usa
a faixa útil do logotipo horizontal claro oficial, com a proporção
original. Outfit Regular e Bold são recursos empacotados, com a licença
SIL OFL junto aos arquivos. O PDF contém as duas fontes incorporadas
e o texto permanece pesquisável. [Licença da Outfit](https://github.com/Outfitio/Outfit-Fonts/blob/main/OFL.txt)

No geral anterior da massa de 50, a tabela perdia as colunas na
continuação e o título de alertas ficava isolado no fim da página 3.
No geral revisado, as páginas 1 e 2 contêm os 50 participantes,
incluindo os dez sem alertas. As páginas 3 a 42 contêm os 80 alertas
com suas 80 capturas. O teste do CT-086 compara os pixels da captura e
confere, na região correspondente do PDF, os IDs da participação,
do evento e da captura. Um cenário adicional confirma a repetição
do participante quando o mesmo grupo ocupa mais de uma página.

O CT-087 confere, no individual, intervalos de uso, troca de
computador, ordenação dos eventos e associação das duas imagens ao
participante da massa de 50. Os testes também cobrem desempate pelo
ID do evento, duas conexões com o mesmo computador, textos longos,
acentos e estados sem alertas, eventos ou capturas.

| PDF em `target/reports` | Páginas antes → depois | Bytes antes → depois |
| --- | ---: | ---: |
| [Geral sintético](../../target/reports/general-report-synthetic.pdf) | 2 → 1 | 76.182 → 70.375 |
| [Geral de 50 participantes](../../target/reports/general-report-50.pdf) | 43 → 42 | 881.941 → 888.955 |
| [Individual sintético](../../target/reports/individual-report-synthetic.pdf) | 2 → 1 | 76.656 → 70.777 |
| [Individual da massa de 50](../../target/reports/individual-report-50.pdf) | 3 → 2 | 64.972 → 58.596 |

PDFBox renderizou todas as páginas a 100 dpi. A inspeção conferiu
as páginas 1, 2, 3, 4 e 42 do geral de 50 em escala A4 e as 42 em
miniatura. Também conferiu as duas páginas do individual da massa
de 50 e a página única de cada exemplo menor. Foram revisados a
continuação da tabela, o começo dos alertas, as transições com captura
e o fechamento de cada PDF. A inspeção foi em tela, com dados e
capturas sintéticos, sem impressão física.

`.\mvnw.cmd -B -ntp clean verify` terminou com código `0` em 5 min 8 s.
O Surefire executou 99 testes, sem falhas, erros ou testes ignorados.
O Spotless aprovou os 48 arquivos Java e o Checkstyle registrou zero
violações. O JaCoCo gerou HTML e XML para 48 classes, com cobertura de
1.157/1.336 linhas e 372/579 ramos. O JAR contém os dois modelos
compilados, o template compartilhado, as fontes, a licença e a marca
em `BOOT-INF/classes/reports/`. O índice Git manteve o mesmo SHA-256.

O [log completo](../../target/t48-visual-validation/clean-verify-complete.log),
o [código de saída](../../target/t48-visual-validation/clean-verify-exit.txt)
e os quatro PDFs anteriores ficam em `target/t48-visual-validation/`.
Os arquivos antigos de `target/compose-t48` foram removidos pelo
`clean`. Os logs e o XML arquivados do RPT-009 foram preservados em
`target/t48-startup/`.

## Inicialização do Report empacotado — 2026-12-06

O Maven executa `spring-boot:repackage` no ciclo de empacotamento.
A imagem do repositório inicia o artefato com
`java -jar /app/report.jar`. Em `ReportApplication`, a configuração
do consumidor só é criada com `ARGOS_REPORT_CONSUMER_ENABLED=true`.
Ela liga o processador e o fluxo de reserva já validados e preserva
ack manual, prefetch 1 e a topologia provisionada pela Infra.

O ambiente do Report injeta `ARGOS_API_URL` com a origem HTTPS interna
do backend, `ARGOS_REPORT_DATA_API_KEY` e
`ARGOS_REPORT_RESERVATION_API_KEY` distintas, além de
`SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_PORT`,
`SPRING_RABBITMQ_USERNAME` e `SPRING_RABBITMQ_PASSWORD`.
O MinIO usa `MINIO_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`,
`MINIO_EVIDENCE_BUCKET`, `MINIO_REPORTS_BUCKET` e
`MINIO_REPORTS_TEMP_BUCKET`. A região padrão é `us-east-1` e o bucket
temporário padrão é `argos-relatorios-temporarios`.
A política de Relatórios é fornecida pela Infra.
O Compose de validação injeta essas variáveis e acrescenta o truststore
do certificado HTTPS sintético. Solicitação pública, estado visível
ao usuário e download permanecem no aceite da T27.

### Evidências do JAR e do RPT-009

Backend `4a0860d20b40c7cc3b9753dda3785b9412956bbb` e Infra
`de20753f5fddf662ac9ecaafe44db09bd9dd708b`, exportados para o Compose
isolado `argos-t48-integrated-startup`. O JAR gerado pelo Maven foi
montado somente para leitura em `/app/report.jar` durante toda a rodada.
O manifesto contém `Main-Class: org.springframework.boot.loader.launch.JarLauncher`
e `Start-Class: br.edu.argos.report.ReportApplication`. Os dois modelos
`.jasper` estão em `BOOT-INF/classes/reports/`.

```sh
docker build --target runtime -t argos-report-t48-runtime:validation .
docker compose -p argos-t48-integrated-startup --env-file .env.t48 -f compose.yaml -f startup.yaml create report
docker compose -p argos-t48-integrated-startup --env-file .env.t48 -f compose.yaml -f startup.yaml start report
```

O override de validação fica em `target/t48-startup/infra/startup.yaml`.
Seu comando de inicialização é
`java -Djavax.net.ssl.trustStore=/tls/trust.p12 -Djavax.net.ssl.trustStorePassword=changeit -jar /app/report.jar`.
O truststore e sua senha são exclusivos da validação local. O build
completo do Dockerfile também concluiu com código `0`.

| Verificação | Resultado |
| --- | --- |
| Inicialização pelo JAR | O RabbitMQ observou um consumidor com prefetch 1 e ack requerido. O pedido inicial chegou a `ready` com recibo da API real e um PDF definitivo no MinIO. |
| RPT-009 durante a parada | `docker compose stop report` deixou zero consumidores e dois pedidos distintos aguardando. A sessão manteve `em_andamento` no PostgreSQL, e a T51 real retornou o alerta sintético inserido no banco durante a parada. Backend, PostgreSQL, RabbitMQ e MinIO permaneceram disponíveis. |
| RPT-009 após a retomada | `docker compose start report` iniciou o mesmo contêiner e o mesmo JAR. Os pedidos geral e individual foram processados. Os dois PDFs, versões, SHA-256, páginas e recibos conferiram. A fila esvaziou, sem `failed` e sem mensagens na DLQ. |

O [resumo do cenário](../../target/compose-t48/startup-3453761352610532202/rpt009.txt)
e os três PDFs com JSON de `ready` ficam em
`target/compose-t48/startup-3453761352610532202`. O SHA-256 do JAR
e os logs ficam em `target/t48-startup`. A validação integrada foi
executada com `.\mvnw.cmd -B -ntp "-Dtest=ReportComposeIT#validatesPackagedStartupAndRpt009" test`
e concluiu com código `0` e um teste aprovado em 63,47 s.

```powershell
.\mvnw.cmd -B -ntp clean verify
$startupVerifyExit = $LASTEXITCODE
```

**BUILD SUCCESS**, código de saída **0**, em **05:50 min**.
Foram 96 testes, sem falhas, erros ou ignorados, 48 arquivos conferidos
pelo Spotless, zero violações do Checkstyle e 47 classes analisadas
pelo JaCoCo. O log está em `target/t48-startup/clean-verify.log`.

## Verificação de aceite anterior à inicialização — 2026-12-06

| Ponto | Situação | Evidência |
| --- | --- | --- |
| Inicialização do consumidor pelo Compose | **Pendente, bloqueia o aceite da T48** | `java -jar target/argos-report-0.0.1-SNAPSHOT.jar` saiu com código `1` e `no main manifest attribute`. O manifesto é do Maven JAR Plugin, sem `Main-Class` e sem o layout Spring Boot `BOOT-INF/`. A aplicação registra o bean de métricas e não registra o listener nem a composição de geração. `ReportFlowTest` verifica a ausência de `SimpleMessageListenerContainer` no contexto da aplicação. |
| RPT-009 | **Pendente** | A CA-03 parou as JVMs de teste, republicou um pedido já concluído e recuperou o recibo em uma reentrega. As sessões semeadas na rodada integrada estavam finalizadas. Falta a evidência de sessão em andamento enquanto o Report está parado, de pedidos novos acumulados na fila e da geração desse backlog após o reinício. |
| Fluxo público da T27 | **Aceite da T27** | A rodada da T48 publicou diretamente em RabbitMQ e verificou o PDF e a mensagem `ready` com recibo. Solicitação pública, estado visível ao usuário e download permanecem no aceite da T27. |

O serviço `report` no `compose.prod.yaml` da Infra em `de20753` é
habilitado pelo perfil `relatorios` e prevê o build a partir de
`REPORT_REF`. Este checkout de `argos-report` não tem Dockerfile na
raiz. O Compose prevê parâmetros de RabbitMQ e MinIO, mas ainda falta
ligar a configuração da aplicação, as duas chaves HTTP e o bucket
temporário ao processo empacotado. As duas validações integradas
existentes partiram explicitamente os listeners em `ReportComposeWorker`,
um executável de teste independente do ponto de entrada da aplicação.

## Validação com backend e Infra integrados — 2026-12-06

| Componente | Commit de develop |
| --- | --- |
| Backend com reserva e T51 | `4a0860d20b40c7cc3b9753dda3785b9412956bbb` |
| Infra com bucket temporário | `de20753f5fddf662ac9ecaafe44db09bd9dd708b` |

O projeto Compose `argos-t48-integrated` foi montado a partir de
`git archive` desses commits. O Compose base da Infra recebeu um override
de teste com serviço backend construído pelo Dockerfile do commit, profile
`local` e portas dinâmicas somente em `127.0.0.1`. A API usou PostgreSQL
e RabbitMQ do projeto e chaves sintéticas distintas para a T51 e a
reserva. Os jobs `rabbitmq-init` e `minio-init` da Infra provisionaram
topologia, credenciais e buckets. Os processos de teste do Report foram
iniciados explicitamente fora do Compose.

`ReportComposeIT` semeia 31 sessões finalizadas, participações, eventos,
evidências e pedidos sintéticos em uma transação PostgreSQL. Os 31 JPEGs
usam a credencial de Evidências e têm SHA-256 registrado no banco.
O teste publica direto em RabbitMQ com a identidade da API. Cada
`ReportComposeWorker` é uma JVM separada e usa a identidade de Relatórios.
O observador usa credenciais administrativas isoladas para conferir
versões e reproduzir a contagem de reentregas. A T27 e o SSE estão fora
deste teste de publicação e geração do Report.

Na CA-03, o teste coordena a ordem do commit condicional por sinais
locais: bloqueia o envio da operação antiga, expira somente a linha da
reserva sintética no PostgreSQL e libera a operação antiga após os
404 da segunda instância. Aquisição, retomada, finalização e recibos
passam pelas rotas HTTP reais. A expiração forçada controla a corrida
independentemente dos 60 segundos de validade definidos pela API.

### Comandos e resultados da rodada integrada

- `git archive` para exportar `de20753` e `4a0860d` em diretórios isolados.
- `docker compose -p argos-t48-integrated --env-file .env.t48 -f compose.yaml -f t48.yaml config --quiet`.
- Com os mesmos argumentos, `up -d --build --wait postgres rabbitmq minio`,
  `run --rm --no-deps --build rabbitmq-init`, `run --rm --no-deps --build minio-init`
  e `up -d --build backend`. O backend respondeu `UP` em `/actuator/health`.
- Exportação das credenciais sintéticas do Compose somente para o processo
  de teste. `T48_BACKEND`, `T48_MINIO` e `T48_RABBIT_PORT` vieram de
  `docker compose port`. `T48_POSTGRES_CONTAINER` apontou para o contêiner
  `argos-t48-integrated-postgres-1`.
- `.\mvnw.cmd -B -ntp -Dtest=ReportComposeIT test` terminou com código **0**.
  Um teste executou os dois cenários na mesma rodada em 59,60 s.
  Os ensaios anteriores identificaram erros de compilação do harness e
  de encerramento da JVM auxiliar, corrigidos antes da rodada aprovada.

| Caso | Resultado observado |
| --- | --- |
| CA-03 | A segunda titular recebeu dois HEAD 404. O commit antigo retornou 200, 949 ms após o segundo 404. O concorrente retornou 412. Foi gravada uma versão definitiva, com os mesmos bytes da versão temporária. Houve três mensagens `ready` com o mesmo recibo, contando a reentrega do broker, e zero `failed`. |
| MQ-013 | 30 pedidos distintos, 15 gerais e 15 individuais. As três JVMs processaram 10 pedidos cada, com prefetch 1 observado no RabbitMQ. Os 30 `ready` tinham recibos distintos e correspondentes à reserva real. Foram conferidos os 30 PDFs, suas versões definitivas únicas, os bytes da versão temporária, o SHA-256, a contagem de páginas, o nome do participante e a presença de imagem. Zero `failed`. |

Evidências da rodada em `target/t48-compose-integrated/evidence`
(`ca03.txt`, `mq013.txt`, PDFs e JSONs com recibos e versões) e
`target/t48-compose-integrated/compose-it.xml`. Os serviços Compose
foram parados após a rodada, com volumes preservados.

```powershell
.\mvnw.cmd -B -ntp clean verify
$verifyT48Exit = $LASTEXITCODE
```

**BUILD SUCCESS**, código de saída **0**, em **05:19 min**.
A suíte padrão executou **96 testes**, sem falhas, erros ou ignorados.
Spotless verificou 47 arquivos, Checkstyle registrou zero violações e
JaCoCo analisou 46 classes. O log está em
`target/t48-compose-integrated/clean-verify.log`. O índice Git manteve o
mesmo SHA-256 e os checkouts vizinhos permaneceram limpos.

## Reserva de geração e finalização por report_id — 2026-12-05

O cliente usa o contrato HTTP de `docs/specs/reserva-geracao-relatorio.md`
no checkout `feat/t48-reserva-geracao-report-id` do backend e carrega
`ARGOS_REPORT_RESERVATION_API_KEY` separadamente da chave da T51. A reserva
ocupada espera o `Retry-After` dentro da entrega. Concessões são renovadas
durante o trabalho e verificadas antes de novas operações. A perda da
concessão interrompe novos efeitos e volta à aquisição.

O Report consulta a chave definitiva e repete a consulta após receber
a concessão, antes de gerar. O PDF novo vai a um bucket temporário
versionado. A API registra a versão
temporária, o SHA-256, o tamanho e as páginas antes do PUT definitivo
com `If-None-Match: *`. Em sondagem assinada com a identidade de Relatórios,
o MinIO `RELEASE.2025-09-06T17-38-46Z` respondeu `404 NoSuchKey` ao PUT
simples condicional de uma chave nova no bucket com Object Lock. Para
esse retorno, o Report usa multipart com a mesma condição no
`CompleteMultipartUpload`, que na sondagem devolveu 200 à primeira
gravação e 412 à segunda. A política definitiva continua sem permissão
para abortar multipart. Uploads incompletos ficam a cargo da limpeza
operacional do MinIO.

Na retomada, uma versão já registrada é lida
pelos mesmos bucket, chave e ID de versão. O Report valida bytes,
metadados e versão definitiva antes de pedir a autorização de `ready`.
Uma finalização registrada impede a publicação de `failed` mesmo que
o HEAD definitivo devolva 404. A publicação confirmada, a reentrega e
o limite continuam a cargo do RabbitMQ.

As mensagens autorizadas carregam o UUID do recibo no header AMQP
`receipt`, mantendo os campos JSON do contrato de mensageria. A validação
do recibo no backend continua na T27. O bucket temporário e sua política
são provisionados só em Testcontainers. O consumidor segue desativado
na aplicação e a T51 segue no cronograma.

A API de reserva e a T51 foram exercitadas com servidor HTTP de teste.
As duas instâncias do consumidor usam conexões separadas ao RabbitMQ
quorum real e clientes separados do MinIO real. O teste de disputa
confere uma única geração e a espera mínima anunciada em `Retry-After`.
Na CA-03, a segunda instância já está no contador 2. A fixture expira a
concessão antiga depois de registrar a finalização e mantém o commit
condicional antigo bloqueado até a nova titular observar `HeadObject`
404, inclusive após adquirir. O commit antigo é liberado primeiro.
Os testes comparam os bytes das versões temporária e definitiva, a
contagem de versões e o recibo em reentrega real. Há também reentrega
de um `failed` autorizado por falha de geração na última tentativa.
Com resposta S3 de escrita ambígua, o fluxo exige um objeto observável
e valida sua versão, metadados e bytes antes de autorizar `ready`.
O fechamento multipart encerra sua conexão HTTP. Se a primeira leitura
de reconciliação falhar no transporte, o cliente tenta essa leitura
mais uma vez.

### Validação da reserva

```powershell
.\mvnw.cmd -B -ntp clean verify
$verifyT48Exit = $LASTEXITCODE
```

BUILD SUCCESS, código de saída **0**, em **05:03 min**. Foram **96 testes**
sem falhas, erros ou ignorados. ReportFlowTest executou 16 casos,
incluindo disputa por reserva, CA-03 e reuso de `failed` autorizado.
Na CA-03, houve um único PDF definitivo com retenção GOVERNANCE,
os bytes conferiram com a versão temporária registrada e a operação
concorrente recebeu HTTP 412. As duas entregas publicaram `ready`
com o mesmo recibo recuperado na reentrega. Não houve `failed` na corrida.
Spotless verificou 45 arquivos, Checkstyle registrou zero violações e
JaCoCo analisou 46 classes.

A execução completa está em `target/t48-reserva-verify.log` e os
relatórios individuais em `target/surefire-reports`. As execuções
focadas anteriores identificaram o 404 do PUT simples e a falha
de transporte na leitura após a disputa. O índice do Git manteve
o mesmo SHA-256 antes e depois.

## Reconciliação de PDF persistido por HeadObject — 2026-12-05

A identidade de Relatórios usa a política da Infra do commit
[`15c3c45e07ae8e0c9da2d0dc892af9a1a8a69da4`](https://github.com/Argos-Exam-Monitor-System/argos-infra/commit/15c3c45e07ae8e0c9da2d0dc892af9a1a8a69da4)
nos testes. As fixtures `minio/provision.sh` e `minio/relatorios-read-write.json`
foram copiadas desse commit.

Antes de publicar `processing` ou chamar a T51, o consumidor consulta
`relatorios/{session_id}/{report_id}.pdf` via `HeadObject`. Se o PDF existe,
valida `sha256` e `pages` dos metadados e publica apenas `ready`. O ack
ocorre depois que o publicador confirma a publicação. HTTP 404 segue
para geração. HTTP 403, falha de comunicação e metadados inválidos
seguem as esperas de 5 s e 15 s e a reentrega do broker. Ao atingir o
limite, a entrega vai à DLQ sem `failed`. O consumidor segue desativado
na aplicação. A coordenação entre instâncias que recebem 404 simultaneamente
continua pendente.

A verificação usa RabbitMQ quorum e MinIO reais em Testcontainers, com
a T51 representada pelo servidor HTTP de teste. O cenário de reentrega
grava um PDF com a identidade de Relatórios, recebe e devolve a mensagem
no broker e deixa o consumidor processar a reentrega. O teste compara
`sha256`, `pages` e `storage_key` de `ready` com os metadados persistidos,
compara os IDs de todas as versões e verifica zero chamadas HTTP e zero
invocações do processador que chama Jasper. Os fluxos existentes de
geração exercitam o 404 com o mesmo provisionamento. Acesso negado e
metadados inválidos exercitam a última entrega real e a DLQ sem status.

Validação executada na raiz com o Maven Wrapper e o código de saída
capturado imediatamente no PowerShell.

```powershell
.\mvnw.cmd -B -ntp clean verify
$verifyT48Exit = $LASTEXITCODE
```

**BUILD SUCCESS, código de saída 0, 05:34 min.** Foram 93 testes, sem
falhas, erros ou ignorados. ReportFlowTest executou 13 casos,
MinioStorageTest 8, RabbitTransportTest 4 e TransportUnitTest 9.
Spotless verificou 40 arquivos, Checkstyle registrou zero violações e
JaCoCo analisou 33 classes. Log em `target/t48-head-verify.log` e
resultados individuais em `target/surefire-reports`. O hash SHA-256 do
índice do Git conferiu antes e depois da alteração e da validação.

## Correção restrita: confirmação de ready após upload — 2026-12-05

ReportMessageConsumer separa a publicação de ready do bloco de geração e
gravação. Se essa publicação lança PublicationException após persistência,
não publica failed nem confirma a entrega. Mantém nack(requeue=true), espera
de 5 s/15 s nos contadores 0/1 e nenhuma espera adicional no contador 2;
o limite e o encaminhamento à DLQ continuam a cargo do RabbitMQ.

TransportUnitTest.unconfirmedReadyAfterPersistenceOnLastDeliveryNeverPublishesFailed
verifica a sequência processing, persistência concluída, ready não confirmado
e nack na entrega 2, sem failed ou ack. A persistência e o timeout são
controlados nesse teste. Os testes existentes de geração realmente falha,
três entregas, esperas e DLQ no broker real foram preservados.

Validação: `.\mvnw.cmd -B -ntp clean verify`, BUILD SUCCESS em 04:52 min:
86 testes, zero falhas, erros ou ignorados; TransportUnitTest: 8;
RabbitTransportTest: 4; MinioStorageTest: 7; ReportFlowTest: 10.
Spotless: 38 arquivos limpos; Checkstyle: zero violações; JaCoCo gerou
o relatório de 32 classes em target/site/jacoco. Log: target/t48-ready-verify.log.
A primeira execução restrita falhou antes do Maven no acesso ao cache pelo
Wrapper (NullArray); a execução com acesso ampliado concluiu o build acima.
O executor PowerShell reportou código 1 apesar do BUILD SUCCESS no log;
os relatórios Surefire confirmam os resultados dos testes.

A recuperação durável após reentrega ou reinício permanece pendente:
não há consulta/reuso do PDF existente, reserva distribuída ou recuperação
durável de ready/failed. A última entrega pode chegar à DLQ com PDF persistido
e ready não confirmado. Esta correção impede failed indevido nessa entrega,
mas não implementa idempotência entre entregas. Consumidor continua desativado
na aplicação; contratos, permissões e topologia não foram alterados.

**Status:** proposta para validação · **Issue:** [argos-report #1](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/1)

## Objetivo e limites

Gerar os PDFs geral e individual de forma assíncrona com Java 21, Spring Boot 4.x, JasperReports 7 e a base Maven do repositório. Os dados relacionais vêm das rotas internas da API (B5/R1). A T48 também prepara a massa de teste de 50 participantes com eventos e prints para a T39.

As rotas internas pertencem à [T51](https://github.com/Argos-Exam-Monitor-System/argos-backend/issues/16). Pedido, estado, download e SSE do lado da API pertencem à [T27](https://github.com/Argos-Exam-Monitor-System/argos-backend/issues/22). Dockerfiles e Compose do sistema pertencem à [T34](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/12). O script k6 e o relatório de escala do LOAD-007 pertencem à [T39](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/19).

## Dependências e fontes

- [T06](https://github.com/Argos-Exam-Monitor-System/argos-backend/issues/9), [T08](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/11) e [T40-report](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/3) estão fechadas. O `develop` do report já tem Maven Wrapper e CI com Spotless, Checkstyle e JaCoCo.
- A T51 está aberta. O exemplo em `argos-backend/application/src/main/java/br/edu/argos/contract/internal/InternalController.java` usa dados estáticos. O [OpenAPI](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/openapi/openapi.json) e `InternalDtos.java`, no mesmo pacote, dão a forma do JSON para começar. Ao ligar a API, confronte a massa com o contrato e a implementação integrados.
- O [registro de decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md) e os [contratos comuns](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/contratos/README.md) prevalecem sobre a exportação em PDF. A decisão `BCK-B5` resolve a divergência conhecida do [C4](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/arquitetura/README.md) sobre acesso ao PostgreSQL. Os nomes de campos e estados desta spec seguem a revisão atual do [contrato de mensageria](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/contracts/messaging.md).
- Para conteúdo e validação, use [RF-45, RF-46, RF-47, RNF-16 e RNF-35](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/requisitos/requisitos.md) e o [Plano de Testes v5.6](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/testes/plano-de-testes.md). O planejamento do report detalha R1–R5. As decisões posteriores refinam R3.

## Etapas

1. **PDF geral com JSON sintético.** Usar o esquema `SessionReportData` com `session`, `participants[]` e `alerts[]`. Exibir título, turma, professor e horários da sessão, entradas e saídas dos participantes e os alertas por participação, com o print vinculado quando disponível. Usar `participation_id` para o vínculo nesta sessão e `evidence.storage_key` para localizar a imagem. Proposta inicial de layout: resumo da sessão, tabela de participantes e seção de alertas com evidências. A massa mínima terá participantes com e sem alerta e ao menos um JPEG sintético resolvido localmente pela chave. O primeiro resultado é um PDF inspecionável com dados de exemplo.
2. **PDF individual e build.** Usar `ParticipantReportData` com `session`, `participant`, `alerts[]` e `timeline[]`. Mostrar os eventos em ordem de linha do tempo, seus alertas e evidências e os computadores utilizados, incluindo um cenário com troca de máquina. Reduzir os JPEGs à largura útil da página, preservando a proporção (R4). Compilar os dois `.jrxml` em `.jasper` no ciclo Maven, empacotar os compilados e verificar que um modelo inválido falha no build (R5).
3. **Mensageria, API, MinIO e resiliência.** Ligar RabbitMQ e MinIO com a topologia e credenciais da T08, aplicar Resilience4j às chamadas da API e do armazenamento e expor métricas de quantidade, falhas, duração e tamanho. Integrar as rotas da T51 quando estiverem disponíveis. Validar reentrega, concorrência e tratamento de falha com RabbitMQ e MinIO em Testcontainers.
4. **Massa de 50 e validação no Compose.** Entregar uma massa sintética reproduzível com 50 participantes, eventos e JPEGs coerentes com os IDs, chaves e hashes de evidência. Documentar como carregar esses dados e objetos para que a API real os devolva e a T39 reutilize a mesma massa com 1 e 3 instâncias (R2). Gerar ambos os PDFs e executar os casos integrados no Compose com API, RabbitMQ e MinIO reais. Registrar o que passou no relatório de resumo de teste da T42.

## Contratos da integração

- **HTTP.** `GET /api/v1/internal/sessions/{id}/report-data` para o geral e `GET /api/v1/internal/sessions/{id}/participations/{participationId}/report-data` para o individual. O OpenAPI prevê `X-API-Key` nas rotas internas. Confirme o cabeçalho na T51 integrada. `participationId` é o ID da participação na sessão.
- **Entrada.** Consumir `api.relatorios.gerar` com ack manual e `prefetch=1`. O pedido usa `report_id`, `session_id`, `type` (`general` ou `individual`), `participation_id` para o individual, `requested_by` e `requested_at`. IDs são UUIDs e datas seguem ISO-8601 em UTC.
- **Saída.** Publicar mensagem persistente com confirmação do broker no exchange `argos.relatorios`, chave `api.relatorios.concluidos`. Enviar `report_id` e `status`: `processing` ao iniciar a geração, `ready` após persistir o PDF com `storage_key`, `sha256` e `pages`, e `failed` com `error` na última falha. Tamanho e duração ficam nas métricas. Confirmar o pedido com ack após persistência e confirmação de `ready`.
- **Tentativas (R3).** O broker controla a contagem na fila quorum com `x-delivery-limit: 2`. Para `x-delivery-count` ausente ou 0, esperar 5 s antes de devolver a mensagem. Para valor 1, esperar 15 s. Para valor 2, publicar `failed` com confirmação e devolver a entrega para a DLQ `api.relatorios.gerar.dlq`. Usar a fila original já provisionada e o mecanismo de reentrega do broker.
- **MinIO e idempotência.** Ler os JPEGs de `argos-evidence`. Gravar em `argos-relatorios` com a chave `relatorios/{session_id}/{report_id}.pdf`. Na reentrega de um pedido já persistido, recuperar os dados do PDF e republicar `ready`. Pedidos concorrentes com o mesmo `report_id` devem resultar em uma única geração. A API deduplica as notificações por `report_id` e `status`.

## Decisões a validar antes da etapa correspondente

- **Layout.** O registro de decisões deixa o leiaute detalhado em aberto. A estrutura da etapa 1 é uma proposta para aprovar após visualizar o primeiro PDF.
- **Idempotência e permissões do MinIO, antes da etapa 3.** A [política atual da T08](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/policies/relatorios-read-write.json) concede `PutObject` no prefixo dos relatórios. Confirmar com a Infra um meio autorizado de consultar existência e recuperar `sha256` e `pages` após reinício, por exemplo, metadados no próprio PDF armazenado e leitura restrita ao prefixo. Validar também como coordenar instâncias antes da geração. Uma checagem de existência seguida de gravação deixa uma corrida entre consumidores. Mesmo uma gravação condicional, sozinha, só protege a escrita: duas instâncias ainda podem renderizar o mesmo PDF.
- **Falha de publicação na última entrega, antes da etapa 3.** Validar a estratégia de recuperação se o broker não confirmar `failed`, pois devolver a entrega após esgotar o limite pode encerrar o pedido na DLQ antes de a API receber o status. Incluir o caso de upload concluído e publicação de `ready` interrompida na verificação de reentrega.
- **Evidência indisponível, antes da integração.** Verificar o tratamento dos estados de evidência com a T51 e o contrato vigente. Separar, no teste, uma evidência que ainda não foi recebida de uma evidência informada como disponível cuja chave está ausente no MinIO. O segundo cenário exercita RPT-008.

## Aceitação e verificação

| Casos e critérios | Evidência esperada |
| --- | --- |
| CT-086, CT-063 e RPT-001 | Inspecionar o geral com a massa sintética e verificar sessão, participantes, horários, alertas e JPEG associado. Repetir a solicitação assíncrona via API no Compose. |
| CT-087, CT-064 e RPT-002 | Inspecionar o individual com eventos ordenados, alertas, evidências e troca de computador. Confirmar que o relatório contém apenas os dados da participação solicitada. Repetir o pedido via API no Compose. |
| MQ-006 e RPT-003 | Confirmar consumo do geral e do individual, publicação de `processing` no início e operações interativas disponíveis durante a geração. |
| MQ-012 e RPT-004 | Verificar o PDF no bucket e a correspondência da chave, hash e páginas em `ready`. No Compose, confirmar atualização do estado na API e notificação à dashboard. |
| MQ-009 e RPT-008 | Forçar falha persistente com objeto ausente. Observar três entregas e os atrasos de 5 s e 15 s; verificar `failed` confirmado, DLQ e fila principal apta a atender outros pedidos. No Compose, confirmar estado falho e possibilidade de novo pedido. |
| MQ-013 e idempotência | Rodar 3 instâncias e 30 pedidos, conferir distribuição e uma geração por pedido. Incluir cópias simultâneas do mesmo `report_id` e a reentrega após upload e antes do ack. Verificar um PDF e republicação de `ready` quando já persistido. |
| RPT-009 | Parar o report durante uma sessão, verificar que ela segue e que os pedidos aguardam na fila, religar o report e confirmar a geração. |
| R4, R5, métricas e massa | Conferir imagens e paginação; verificar compilados no JAR e falha de build com modelo inválido; conferir métricas em sucesso e falha; gerar os dois PDFs a partir da massa de 50 e documentar a carga para T39. |
| CI e entrega | Executar `./mvnw clean verify` ou `./mvnw.cmd clean verify` no PowerShell. Conferir testes executados, Spotless, Checkstyle e relatórios JaCoCo. Registrar resultados reais com fixture e Compose, marcar os casos aprovados, obter revisão de outro colaborador e integrar a `develop` por PR. |

## Implementação autorizada da etapa 1 — 2026-12-04

O responsável autorizou nesta conversa somente o PDF geral local, conforme
o plano: três participações (duas com alertas e uma sem), JSON da T51, JPEG
sintético, A4 e horários UTC. O conteúdo anterior desta spec foi preservado.
A branch `feat/gerar-relatorios` foi criada a partir do HEAD de `develop`.

### Implementação e contratos conferidos

- DTOs em `src/main/java/br/edu/argos/report/model/SessionReportData.java`;
  renderizador em `src/main/java/br/edu/argos/report/GeneralReportRenderer.java`;
  modelo em `src/main/resources/reports/general-report.jrxml`.
- Massa, carregamento e resolução do JPEG exclusivamente em `src/test`.
  O renderizador recebe dados e imagens já resolvidos por storage_key.
  O vínculo dos alertas usa participation_id e valida participant_id;
  participações duplicadas também são rejeitadas.
- Campos opcionais ausentes têm texto de apresentação, sem “null”.
  A imagem é ajustada preservando proporção; a compilação ocorre em memória
  ao renderizar, sem plugin de compilação JRXML no ciclo Maven.
- OpenAPI de argos-backend/develop: blob
  `6d5a8fba44892a83cf0be3ce42d10b3e331767dd`;
  InternalDtos.java: blob `3b24d64359a8c00d392d26a144c31a5e504a23f6`.
  Continuam sendo contrato de exemplo da T51; não houve chamada à API.
- Mantida a decisão BCK-B5: sem acesso ao PostgreSQL. A divergência do C4
  já registrada nesta spec não foi incorporada à implementação.

### Comandos e resultados observados

- `git branch --show-current`, `git status --short`, `git diff` e
  `git diff --cached`: conferidos antes das edições.
- `.\mvnw.cmd -B -ntp help:effective-pom "-Doutput=target/effective-pom.xml"`:
  BUILD SUCCESS. Parent gerencia Jackson 2.21.7 e JUnit Jupiter 6.0.3.
- `dependency:get` para jasperreports, jasperreports-pdf, jasperreports-fonts
  e jasperreports-jdt 7.0.8 e PDFBox 3.0.6: todos resolveram com sucesso
  antes de fixar essas versões no POM.
- `.\mvnw.cmd -B -ntp spotless:apply dependency:tree "-DoutputFile=target/dependency-tree.txt" test`:
  fontes formatadas; primeira execução identificou que Jasper exige mapa
  mutável de parâmetros. Corrigido passando uma cópia mutável ao preenchimento.
  A árvore também motivou manter Jackson Databind no escopo de compilação,
  pois o próprio Jasper precisa dele.
- `.\mvnw.cmd -B -ntp test`: BUILD SUCCESS após a correção.
- `.\mvnw.cmd -B -ntp clean verify`: BUILD SUCCESS, 7 testes executados,
  zero falhas, zero erros e zero ignorados. Spotless 2.46.1 aprovado;
  Checkstyle 3.6.0 com zero violações; Enforcer aprovado.
- JaCoCo 0.8.16 executou prepare-agent e report, analisando 8 classes.
  Relatórios HTML/XML em `target/site/jacoco/`: 86/87 linhas e 32/40
  ramos cobertos; não há limiar mínimo configurado.
- `.\mvnw.cmd -version`: Maven 3.9.11, Java 21.0.12, Windows 11.
- O Wrapper inicialmente não conseguiu acessar o cache no sandbox e o Git
  não conseguiu criar a referência da branch; ambos funcionaram com a
  execução autorizada fora do sandbox, sem alterações no Wrapper.

### Evidência parcial de CT-086

Gerado `target/reports/general-report-synthetic.pdf`, 2 páginas A4,
76.182 bytes nesta execução. O teste verifica texto da sessão, nomes,
matrículas, entradas/saídas, UTC, participantes sem alerta, identificação
dos alertas, ausência de “null” e um objeto de imagem de 960 × 540 no PDF.
Os testes negativos verificam participação inexistente, participant_id
divergente, participação duplicada, JPEG disponível ausente, imagem não
resolvida e hash divergente. Também foi gerada uma sessão sem alertas.

O JPEG da massa é integralmente sintético e seu SHA-256 foi conferido:
`27c968ebb829ad7242dff85c344c993a16a8181a0bfb4c10ed8e2d1caecb498d`.

As duas prévias PNG renderizadas do PDF foram inspecionadas: textos legíveis,
acentos e horários UTC presentes, Carla sem alertas, JPEG associado a Ana
e proporcional, sem cortes aparentes. A segunda página contém o alerta de
Bruno e tem bastante espaço livre. A aprovação do layout e eventual
compactação dessa paginação ficam para revisão humana.

CT-086 tem evidência parcial com dados de exemplo; CT-063 e RPT-001 não
estão concluídos, pois dependem da integração assíncrona. Esta entrega não
conclui a T48 nem implementa o individual, o build dos modelos, integrações
ou a massa de 50 participantes.

### Organização para três commits posteriores

Nenhum stage, commit, push ou PR foi realizado. Proposta para a revisão:

1. `feat: gerar PDF geral com JasperReports 7` — POM, DTOs, renderizador e JRXML.
2. `test: validar relatório geral com massa sintética` — carregador, testes,
   JSON e JPEG em src/test.
3. `docs: registrar reprodução e evidências da etapa 1 da T48` — README e esta spec.

Não incluir nesses commits as alterações preexistentes de .idea, a exclusão
preparada da T03 ou a movimentação preparada da T40. A comparação final de
`git diff --cached --binary` com a captura inicial confirmou igualdade exata.
O SHA-256 de .idea/misc.xml também permaneceu inalterado. `git diff --check`
não apontou erros. A conferência pontual da massa contra o OpenAPI consultado
não encontrou divergências de campos obrigatórios, tipos, enums, UUIDs ou
datas UTC; essa conferência não substitui a futura integração com a T51.

## Continuação autorizada — PDF individual local

Neste passo, o responsável autorizou o PDF individual com ParticipantReportData,
linha do tempo, alertas, evidência sintética e dois computadores. A compilação
em memória dos dois JRXML será mantida. A compilação no ciclo Maven da etapa 2
fica para o próximo passo, após a inspeção do individual. O geral será
revalidado junto com os novos testes. As alterações locais e o índice serão
preservados; resultados e evidência parcial de CT-087 serão registrados abaixo.

### Resultado do individual — evidência sintética parcial de CT-087

Implementado em 04/12/2026 na mesma branch `feat/gerar-relatorios`:

- `model/ParticipantReportData.java` reutiliza os tipos comuns do geral e
  representa TimelineEntry conforme o OpenAPI. Os blobs de OpenAPI e
  InternalDtos.java foram reconferidos e permanecem iguais aos registrados
  na etapa 1. A massa passou na conferência pontual de campos obrigatórios,
  tipos, enums, UUIDs e datas UTC contra ParticipantReportData.
- `IndividualReportRenderer.java` e `reports/individual-report.jrxml`
  geram somente a participação solicitada. `ReportFormatting.java`
  compartilha resumo da sessão, datas UTC e opcionais com o geral.
- Massa em `src/test/resources/fixtures/individual/participant-report-data.json`:
  Ana Sintética, LAB-1 de 12:50 a 13:30 e LAB-4 de 13:35 a 14:50 UTC;
  eventos comuns às 13:00:10 e 13:36:00 e alerta às 13:01:00 UTC.
  O JPEG sintético da etapa 1 foi reutilizado, com a mesma storage_key
  e SHA-256, e associado ao event_id do alerta.
- O carregamento segue em `ReportFixture`, em src/test; o renderizador
  recebe os dados e as imagens resolvidas. Nenhuma dependência foi adicionada.
  Ambos os modelos continuam compilados em memória durante a geração.

`.\mvnw.cmd -B -ntp spotless:apply clean verify`: **BUILD SUCCESS**.
13 testes executados: 7 do geral e 6 do individual, zero falhas, erros ou
ignorados. Spotless aprovado (8 fontes), Checkstyle com zero violações,
Enforcer aprovado e JaCoCo 0.8.16 gerado: 12 classes, 187/192 linhas e
75/96 ramos cobertos. Relatórios em `target/surefire-reports/` e
`target/site/jacoco/`.

Os testes do individual conferem ordem dos eventos com entrada invertida,
ordem e conteúdo dos dois computadores, imagem na mesma página do evento
correto, legenda entre o alerta e o próximo evento, formato A4, UTC e ausência
de dados de Bruno/Carla. Também rejeitam resposta de outra participação,
alerta de outra participação, evidência inconsistente entre alerta/timeline,
alerta ausente da timeline e imagem disponível não resolvida.

Gerado `target/reports/individual-report-synthetic.pdf`: 2 páginas A4,
76.656 bytes nesta execução. As duas prévias PNG foram inspecionadas:
conteúdo legível, horários e troca de computador presentes, sequência
cronológica, JPEG proporcional junto ao alerta, sem cortes aparentes.
O geral também foi regenerado e seus sete testes continuam aprovados.

**Limite do contrato:** TimelineEntry não informa participation_id nem
connection_id. A pertença dos eventos comuns vem da resposta individual
da T51; não é possível verificar isoladamente a participação de um evento
comum só por esse objeto. O renderizador confere a participação solicitada
contra participant, os alertas contra participant/participation/connection,
a correspondência por event_id e a chave da evidência. A futura integração
deve verificar o recorte dos eventos na API real.

CT-087 recebe evidência parcial com dados sintéticos; CT-064 e RPT-002 seguem
pendentes da integração. A aprovação humana do layout e a compilação dos
dois modelos no Maven permanecem para os próximos passos.

## R5 — compilação dos modelos no build

O responsável autorizou a compilação dos dois JRXML pelo plugin oficial
net.sf.jasperreports:jasperreports-maven-plugin, alinhado à propriedade
jasperreports.version, em process-classes. Saída: target/classes/reports/.
Os renderizadores passam a carregar os .jasper pelo classpath, sem compilação
na geração do PDF. Os testes existentes exercitarão esse fluxo; o modelo
inválido será testado somente em cópia temporária, com testes desabilitados.
As etapas anteriores acima ficam preservadas como histórico. Integrações e
commits permanecem fora deste passo.

### Resultados de R5 — 04/12/2026

Configuração implementada em `pom.xml`:

- Plugin oficial `net.sf.jasperreports:jasperreports-maven-plugin`, versão
  `${jasperreports.version}` (7.0.8), execução `compile-report-templates`,
  goal `compile` na fase `process-classes`.
- Entrada `${project.basedir}/src/main/resources/reports`; saída
  `${project.build.outputDirectory}/reports`.
- Os JRXML foram excluídos da cópia dos recursos. Somente os modelos
  compilados seguem no JAR. Nenhuma alteração de conteúdo dos JRXML.
- GeneralReportRenderer e IndividualReportRenderer carregam, via classpath,
  `/reports/general-report.jasper` e `/reports/individual-report.jasper`,
  respectivamente, usando `JRLoader.loadObject`. Não há compilação durante
  a geração dos PDFs nem fallback para JRXML.
- A dependência direta de jasperreports-jdt foi removida da aplicação;
  o compilador é fornecido pelo plugin. Os testes existentes não foram
  alterados e exercitam o mesmo carregamento dos modelos compilados.

Referência técnica: [documentação oficial do plugin Maven](https://jasperreports.sourceforge.net/sample.reference/maven/README.html).
Os parâmetros também foram conferidos no descriptor da versão 7.0.8 pelo
próprio Maven.

Comandos e resultados no repositório:

1. `.\mvnw.cmd -B -ntp help:describe "-Dplugin=net.sf.jasperreports:jasperreports-maven-plugin:7.0.8" "-Dgoal=compile" -Ddetail`:
   BUILD SUCCESS; confirmados sourceDirectory, outputDirectory e skip.
2. `.\mvnw.cmd -B -ntp spotless:apply`: BUILD SUCCESS; imports dos dois
   renderizadores formatados.
3. `.\mvnw.cmd -B -ntp clean verify`: **BUILD SUCCESS**, exit 0, 31,580 s.
   O log confirmou `jasperreports:7.0.8:compile (compile-report-templates)`
   e `Compiling 2 report design files` após a compilação Java e antes dos
   testes. 13 testes executados (7 geral, 6 individual), zero falhas, erros
   ou ignorados. Spotless aprovado, Checkstyle com zero violações e Enforcer
   aprovado. JaCoCo 0.8.16 gerou HTML/XML: 12 classes, 187/192 linhas e
   75/96 ramos cobertos.
4. `& 'C:/Program Files/Java/jdk-21.0.12/bin/jar.exe' tf target/argos-report-0.0.1-SNAPSHOT.jar`:
   confirmados `reports/general-report.jasper` e
   `reports/individual-report.jasper`; nenhum JRXML no JAR.
   Os arquivos em target/classes/reports têm 23.572 e 21.995 bytes.
5. PDFs regenerados em `target/reports/general-report-synthetic.pdf`
   (76.182 bytes) e `target/reports/individual-report-synthetic.pdf`
   (76.656 bytes), ambos com duas páginas. Os hashes SHA-256 das quatro
   prévias PNG são idênticos aos registrados imediatamente antes desta
   mudança, além das verificações textuais e de imagens dos testes.
6. `rg -n 'JasperCompileManager|compileReport|\\.jrxml' src/main/java src/test/java`:
   nenhuma ocorrência. Os renderizadores e testes não compilam modelos.
7. `git diff --check`: sem erros.

Durante a execução do plugin, o log apresentou
`Log4j API could not find a logging provider`. Isso não impediu a compilação
dos modelos válidos, os testes ou o empacotamento; nenhuma configuração de
logging da aplicação foi acrescentada neste passo.

### Teste negativo de R5, independente dos testes

Criada cópia temporária exclusiva em
`%TEMP%/argos-report-r5-178a84d5096d4643b9b825040c153ae7`, contendo POM,
Wrapper, .mvn, config e src, sem .git. Apenas nessa cópia, a expressão
`$P{TITLE}` de general-report.jrxml foi substituída por
`missingR5Symbol`, mantendo XML válido com expressão Java inválida.

Executado na raiz da cópia:

```powershell
.\mvnw.cmd -B -ntp clean verify "-Dmaven.test.skip=true"
```

Resultado: **BUILD FAILURE**, exit 1, no goal
`net.sf.jasperreports:jasperreports-maven-plugin:7.0.8:compile`.
O log identificou general-report.jrxml e
`missingR5Symbol cannot be resolved to a variable`.
Spotless, Checkstyle, Enforcer e compilação Java haviam passado.
O build parou em process-classes antes de testCompile/Surefire, comprovando
que a rejeição não depende dos testes. A cópia temporária foi removida após
a validação, com caminho resolvido e conferido dentro de TEMP.

Os hashes dos dois JRXML originais e de .idea/misc.xml permaneceram
inalterados. A comparação do diff preparado no índice com a captura inicial
deste passo confirmou igualdade exata. Sem stage, commit, push ou PR.

R5 validada localmente para os dois modelos. A entrega encerra no build;
as integrações, os casos que dependem do Compose e os commits ficam para
depois. As evidências sintéticas de CT-086/CT-087 continuam parciais.

## Transporte RabbitMQ — escopo autorizado

Implementar consumidor/publicador Spring AMQP com ack manual, prefetch 1,
mensagens persistentes, mandatory e publisher confirms. A topologia é da T08:
RabbitMQ 3.13.7-management-alpine, filas quorum, x-delivery-limit 2 e DLQs
classic. A aplicação não declara topologia nem ativa um consumidor neste
passo. ReportProcessor é somente um contrato; a implementação controlada
existe em src/test. A ligação à geração/persistência reais fica pendente.

Validação prevista: Testcontainers com definitions.json da Infra e as
permissões de provision.sh; sucesso, três falhas com esperas reais de 5/15 s,
failed antes do nack final e DLQ por delivery_limit. Confirm negativo e
timeout serão injetados em testes unitários; retorno não roteado também
será exercitado no broker real. Falha de confirmação de failed na última
entrega continua pendente de decisão antes de ativar o fluxo real.

### Implementação e fontes conferidas

O pacote `src/main/java/br/edu/argos/report/messaging` contém o contrato
ReportProcessor, os DTOs do pedido/status, o consumidor, o publicador e a
fábrica do container. O container usa ack manual, prefetch 1 e não inicia
automaticamente; não há bean de consumidor nem processador real registrado.
O processador controlado pertence exclusivamente a src/test.

O publicador usa mensagem persistente, content_type application/json,
message_id igual a report_id, mandatory e confirms correlacionados. Retorno
não roteado, confirmação negativa e timeout causam PublicationException.
O consumidor só envia ack após o processador retornar os metadados da
persistência e a publicação de ready terminar com confirmação. As esperas
ocorrem no consumidor antes de basicNack(requeue=true), sem publicação na
fila de entrada. A última entrega tenta publicar e confirmar failed antes
do nack. Pedidos inválidos sem identidade confiável são rejeitados à DLQ.

Referências consultadas em develop:

- [Contrato de mensageria do backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/contracts/messaging.md),
  blob `796d110d586f0047a76b2334e6eb28d7499439be`.
- [Topologia T08](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/rabbitmq/definitions.json),
  blob `f941c592e955bb10fe85efe6bb405febdd3a9720`; cópia em
  `src/test/resources/rabbitmq/definitions.json` conferida contra a fonte.
- [Permissões T08](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/rabbitmq/provision.sh),
  blob `454c73bca8a7609a50ed50be77d5c0642a04c6b6`.
- [Compose da Infra](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/compose.yaml),
  blob `c02d059cc1570cfa8b6762de40b6a2fa50b496cb`:
  `rabbitmq:3.13.7-management-alpine`.

O POM acrescenta spring-rabbit (4.1.2) e testcontainers-rabbitmq (2.0.5,
escopo test), com versões gerenciadas pelo parent. JavaTimeModule também
atende à desserialização dos pedidos. README documenta a execução e os
limites desta etapa.

### Verificação do transporte

RabbitTransportTest inicia um broker isolado, importa a topologia completa
e cria as três identidades com as permissões da T08. O usuário report não
configura recursos e só pode publicar em argos.relatorios e consumir
api.relatorios.gerar. As senhas são sintéticas e geradas por execução.
Docker indisponível faz o teste falhar, sem ignorar a integração.

Os quatro cenários com broker real são:

1. Sucesso com persistência controlada bloqueada por latch: processing
   precede o processamento, ready só aparece após a liberação, o segundo
   pedido aguarda pelo prefetch 1 e as entregas são confirmadas.
2. Três falhas de processamento: contagens normalizadas 0, 1 e 2, esperas
   reais de pelo menos 5 s e 15 s, três processing e failed confirmado;
   mensagem original chega à DLQ com x-death.reason=delivery_limit.
3. Binding de saída removido antes de failed: retorno não roteado é
   reconhecido como falha, apenas os três processing são confirmados,
   e a mensagem original ainda chega à DLQ pelo limite do broker.
4. Publicação em argos.api com a identidade report é recusada com código
   AMQP 403, comprovando a restrição que impede republicar o pedido.

TransportUnitTest cobre sete cenários: ordem persistência/ready/ack,
contagens ausente e explícitas 0/1/2, ready sem confirmação, failed sem
confirmação, confirm negativo, timeout e return apesar de confirm positivo.
Confirmação negativa e timeout são injetados; não são falhas provocadas
no broker real. O retorno não roteado também é verificado no broker real.

### Pendência obrigatória antes de ativar o consumidor real

Se failed não for confirmado na última entrega, esta implementação registra
um aviso fixo e envia nack(requeue=true). Com x-delivery-count=2, o broker
encaminha o pedido à DLQ. Portanto, **a chegada à DLQ não garante que a API
recebeu failed**. O teste com binding removido demonstra esse caso. Em
timeout, a publicação ainda pode ter sido aceita pelo broker, e o estado
é ambíguo. A recuperação e a reconciliação desse status precisam de decisão
e validação antes de ativar o consumidor; não há garantia de atualização
final nem mecanismo de recuperação implementado neste passo.

Esta etapa valida o transporte de MQ-RT-18 e a espera de 0412-espera com
processador sintético. É evidência parcial de RPT-005 (publicação dos
estados) e RPT-008 (três falhas e DLQ); estado exibido na API e reprocessamento
ainda dependem da integração e da recuperação pendente. Não comprova
geração/persistência real, idempotência
distribuída nem integração da API, Evidence e MinIO no Compose. CT-086 e
CT-087 continuam com a evidência sintética parcial já registrada; a T48
permanece aberta para a integração completa.

### Comandos e resultados observados — transporte (04/12/2026)

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=TransportUnitTest,RabbitTransportTest"
.\mvnw.cmd -B -ntp clean verify
```

Na preparação, foram corrigidos o acesso a um getter protegido no teste
e o fechamento redundante de um canal que o broker já havia encerrado com
403. A validação final completa terminou às 19:44:41 -03:00 com
**BUILD SUCCESS**, exit 0, em 1 min 58 s. O log foi preservado em
`%TEMP%/argos-report-t48-transport-verify.log`.

- 24 testes executados, zero falhas, erros ou ignorados: 7 do PDF geral,
  6 do individual, 7 unitários de transporte e **4 com RabbitMQ real**.
  RabbitTransportTest levou 83,65 s; não houve substituição por mocks
  nem exclusão dos testes com Docker.
- Spotless: 19 arquivos Java conferidos, nenhum ajuste necessário.
  Checkstyle: zero violações. Enforcer: Java/Maven aprovados.
- JaCoCo gerou HTML/XML em `target/site/jacoco`: 288/304 linhas,
  96/130 ramos e 42/42 métodos cobertos. O POM gera relatório de cobertura,
  sem limite mínimo configurado.
- `target/transport/three-failures.txt`: header observado `[null, 1, 2]`
  (null representa ausência), intervalos **5.051 ms e 15.022 ms**,
  confirmações `[processing, processing, processing, failed]` e
  DLQ com motivo `delivery_limit`.
- `target/transport/failed-unrouted.txt`: header `[null, 1, 2]`,
  intervalos **5.136 ms e 15.044 ms**, somente os três processing
  confirmados e DLQ com motivo `delivery_limit`. O aviso sobre failed
  não confirmado é esperado neste teste e no teste unitário correspondente.
- PDFs regenerados: `target/reports/general-report-synthetic.pdf`
  (76.182 bytes) e `target/reports/individual-report-synthetic.pdf`
  (76.656 bytes). Os testes de conteúdo e evidências anteriores passaram.
- Inspeção com `jar tf`: presentes `reports/general-report.jasper` e
  `reports/individual-report.jasper`; classes de testes e definitions.json
  de teste não foram empacotados.
- `git diff --check`: sem erros. Branch preservada: feat/gerar-relatorios.
  O índice mantém somente a exclusão de docs/spec/t03-report-spec.md
  (blob anterior 47de0bf) e a movimentação, sem alteração de conteúdo,
  de docs/spec/t40-report-spec.md para docs/specs/t40-report-spec.md
  (blob 147efdc), iguais ao estado inicial. O SHA-256 de .idea/misc.xml
  permanece `561FD2A900BADAA485643B1ADBF21364D6A0C6DDB3A09A74C09C71FD19CCB78C`.
  Nenhum stage, commit, push ou PR foi realizado.

Etapa encerrada na validação do transporte; o consumidor real permanece
sem ativação, aguardando geração/persistência integradas e a resolução
da confirmação final pendente.

## Armazenamento S3 — escopo autorizado

Adicionar adaptador com AWS SDK S3 v2, endpoint/região/buckets/credencial de
Relatórios externos. Ler JPEGs pela evidence.storage_key em argos-evidence,
validar SHA-256 e decodificação, e gravar PDFs application/pdf na chave
relatorios/{session_id}/{report_id}.pdf em argos-relatorios. Retornar os
metadados contratuais somente depois do upload, calculando o SHA-256 dos
bytes e contando as páginas do PDF. Os renderizadores continuam recebendo
imagens resolvidas e usando modelos compilados no build.

Validar em Testcontainers com as releases de servidor e cliente mc do
Compose da T08, Dockerfile, provision.sh e políticas copiados da Infra em
src/test/resources/minio. Uma identidade de provisionamento sintética,
separada da identidade de Relatórios e restrita aos testes, cria os buckets,
semeia JPEGs e inspeciona os objetos. Cobrir os dois PDFs e as recusas por
JPEG ausente e escrita fora do prefixo. Não ativar o consumidor.

A política atual permite GetObject/GetObjectVersion em evidências e
PutObject em argos-relatorios/relatorios/*, mas não permite GetObject,
HeadObject ou ListBucket em argos-relatorios. A consulta do PDF existente,
a coordenação entre instâncias e a recuperação de failed permanecem
pendências da integração. Não ampliar permissões para contorná-las.

### Implementação do adaptador e configuração

- `src/main/java/br/edu/argos/report/storage/S3StorageConfiguration.java`:
  cria cliente S3 com endpoint, região, buckets e credencial dedicada
  injetados externamente. `openFromEnvironment()` exige MINIO_ENDPOINT,
  MINIO_REGION, MINIO_EVIDENCE_BUCKET, MINIO_REPORTS_BUCKET,
  MINIO_RELATORIOS_ACCESS_KEY e MINIO_RELATORIOS_SECRET_KEY. Usa path-style,
  timeout de chamada de 30 s e de tentativa de 10 s; não usa a cadeia padrão
  de credenciais nem parâmetros root. Não registra segredos.
- `src/main/java/br/edu/argos/report/storage/S3ReportStorage.java`:
  resolve evidências disponíveis, valida SHA-256/JPEG, grava PDFs e retorna
  StoredReport. Hash e pages também são metadados do objeto. O adaptador
  assume o fechamento do S3Client; o chamador usa try-with-resources.
- `pom.xml`: AWS SDK S3 2.59.16, resolvido com dependências transitivas
  antes da adoção; PDFBox 3.0.6 passa a dependência de produção para contar
  páginas antes do upload. Nenhum renderizador ou modelo foi alterado.
- `src/test/java/br/edu/argos/report/MinioStorageTest.java` e
  `src/test/resources/minio/`: ambiente real isolado, cópias das fontes
  T08 e processamentos com os JSON/JPEG sintéticos existentes. O teste usa
  a mesma configuração externa e o mesmo adaptador do código de produção.
- `src/test/java/br/edu/argos/report/MinioTestImages.java`: prepara as imagens
  pelo Docker CLI/BuildKit com limite de 15 minutos por build e logs em
  target/minio. Testcontainers administra os containers e a rede. Não exige
  imagens prontas nem utiliza o Compose local; CLI e Testcontainers devem
  apontar para o mesmo engine Docker.
- `.gitattributes`: LF obrigatório para o provision.sh executado no Linux.
  README documenta configuração, reprodução, saídas e limitações.

Fontes conferidas no develop da Infra (hashes dos blobs):

| Fonte | Blob |
| --- | --- |
| [compose.yaml](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/compose.yaml) | c02d059cc1570cfa8b6762de40b6a2fa50b496cb |
| [minio/Dockerfile](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/Dockerfile) | 6b6d95e8e49f4b2846b605857210c815ee646f0b |
| [minio/provision.sh](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/provision.sh) | a476937598484215708546898dd22e1cd8aa3d27 |
| [relatorios-read-write.json](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/policies/relatorios-read-write.json) | bf16ebb6e3a15cafa5afa8573b53ba7aad78ef0f |
| [api-read.json](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/policies/api-read.json) | 952cde7a482719e9fbc8e796db4074addc35fb18 |
| [evidencias-write.json](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/minio/policies/evidencias-write.json) | 7c8d30ff4d526290e4df645f59fcb0f9100bc6bf |

As cinco cópias em src/test/resources/minio mantêm o conteúdo da fonte;
somente finais de linha do script foram normalizados para LF. Não há
credenciais de provisionamento em src/main ou nos recursos empacotados.
A [configuração de endpoint do AWS SDK](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/endpoint-config.html)
requer região de assinatura mesmo com endpoint explícito; o adaptador a
recebe externamente. A identidade de provisionamento só existe no teste,
com segredo gerado a cada execução, separada da identidade de Relatórios.

### Validação com MinIO real

MinioStorageTest executa seis testes, sem mocks de S3:

1. `readsJpegAndStoresGeneralPdf`: JPEG lido pela credencial de Relatórios,
   geral renderizado com o .jasper compilado, upload e download pela
   identidade observadora. Confere sessão, três participantes, participante
   sem alerta, evidência, imagem de 960 × 540, bytes exatos, chave, MIME,
   SHA-256, duas páginas e metadados do objeto.
2. `readsJpegAndStoresIndividualPdf`: mesmo fluxo para uma única
   participação; confirma Ana, LAB-1 e LAB-4, sem Bruno/Carla, com evidência,
   imagem, duas páginas, bytes, chave, MIME e SHA-256 corretos.
3. `missingAvailableJpegAbortsBeforeUpload`: referência declarada received
   sem objeto retorna HTTP 404/NoSuchKey; não é tratada como ausência normal
   de evidência. A identidade observadora confirma que nenhum PDF foi gravado.
4. `rejectsEvidenceWithMismatchedHash`: JPEG existente com hash declarado
   divergente é rejeitado antes de ser entregue ao renderizador.
5. `reportPolicyForbidsWritingOutsidePrefixAndChangingEvidence`: HTTP 403
   para PutObject fora de relatorios/*, PutObject em argos-evidence e
   DeleteObject de evidência, usando a credencial de Relatórios.
6. `reportPolicyCannotInspectExistingPdf`: após um upload permitido, a
   credencial de Relatórios recebe HTTP 403 em HEAD, GET, listagem e exclusão
   do PDF. A inspeção dos objetos nos testes usa somente a outra identidade.

O provisionamento executa o script T08 completo com políticas inalteradas,
incluindo Object Lock, retenção governance de 180 dias e lifecycle. O teste
confere Object Lock habilitado e a existência de version_id no PDF gravado.
Isso não equivale a validar o decurso da retenção de 180 dias nem a garantir
idempotência: a política de PutObject permite criar outra versão da chave.

O ambiente inicial de construção por ImageFromDockerfile ficou esperando
BuildImageResultCallback.awaitImageId, sem conclusão, e a JVM desse teste
foi interrompida. Os builds das mesmas fontes pelo Docker CLI haviam passado.
O helper passou a usar BuildKit, com logs e timeout, mantendo os mesmos
Dockerfile, releases e testes. A cópia do provision.sh foi normalizada para
LF antes da execução validada. Não houve alteração da política para fazer
os testes passarem.

Comandos executados:

```powershell
.\mvnw.cmd -B -ntp dependency:get "-Dartifact=software.amazon.awssdk:s3:2.59.16"
docker build --target server --build-arg MINIO_VERSION=RELEASE.2025-09-06T17-38-46Z -t argos-report-test-minio:2025-09-06 src/test/resources/minio
docker build --target client --build-arg MC_VERSION=RELEASE.2024-10-29T15-34-59Z -t argos-report-test-mc:2024-10-29 src/test/resources/minio
.\mvnw.cmd -B -ntp spotless:apply test "-Dtest=MinioStorageTest"
.\mvnw.cmd -B -ntp clean verify
```

Resolução do SDK e builds CLI: exit 0. Execução direcionada após o ajuste:
BUILD SUCCESS, exit 0, seis testes aprovados, nenhum ignorado, em 52,237 s
(28,93 s em MinioStorageTest). Os comandos Docker avulsos foram usados na
preparação; o helper faz o build automaticamente, com tags próprias, na
execução dos testes. O clean verify não depende dessas imagens avulsas.

Evidência parcial de RPT-004: PDFs persistidos e metadados conferidos em
MinIO real. CT-086/CT-087 ganham a evidência de imagens lidas de S3 e PDFs
armazenados com massa sintética. A referência/estado no backend, MQ-012,
CT-063/CT-064 e o fluxo completo de RPT-008 continuam pendentes da integração.
Consulta de PDF existente, coordenação entre instâncias e recuperação de
failed permanecem abertas; nenhum consumidor real foi ativado.

### Resultado final do armazenamento — 04/12/2026

`.\mvnw.cmd -B -ntp clean verify`: **BUILD SUCCESS**, exit 0, em 2 min 17 s,
finalizado às 20:20:15 -03:00. Log completo em
`%TEMP%/argos-report-t48-storage-verify.log`.

- **30 testes**, zero falhas, erros ou ignorados: 7 geral, 6 individual,
  7 unitários de transporte, 4 RabbitMQ real e **6 MinIO real**.
  MinioStorageTest executou os seis cenários acima em 15,77 s; não houve
  exclusão de testes, substituição do broker/S3 por mocks ou uso de root
  pelo adaptador sob teste.
- Spotless conferiu 23 arquivos, todos formatados; Checkstyle reportou
  zero violações. Enforcer aprovou Java/Maven. Jasper compilou os dois
  modelos durante process-classes.
- JaCoCo gerou HTML/XML em target/site/jacoco, analisando 22 classes:
  363/388 linhas, 121/176 ramos e 55/56 métodos cobertos. Não há limiar
  mínimo de cobertura configurado no POM.
- JAR contém os dois .jasper e o adaptador; os helpers, script de
  provisionamento, políticas e demais fixtures de teste ficam fora dele.
- O índice foi comparado com a captura inicial de git diff --cached
  --binary e permaneceu exatamente igual: exclusão preparada da T03 e
  movimentação preparada da T40. .idea/misc.xml mantém o SHA-256
  `561FD2A900BADAA485643B1ADBF21364D6A0C6DDB3A09A74C09C71FD19CCB78C`.
  Branch feat/gerar-relatorios preservada; git diff --check sem erros.
  Sem stage, commit, push ou PR.

Objetos verificados no bucket argos-relatorios e baixados para inspeção:

| PDF | Chave no bucket | Páginas | Bytes |
| --- | --- | --- | --- |
| `target/reports/general-report-minio.pdf` | `relatorios/10000000-0000-4000-8000-000000000001/a0000000-0000-4000-8000-000000000001.pdf` | 2 | 76.182 |
| `target/reports/individual-report-minio.pdf` | `relatorios/10000000-0000-4000-8000-000000000001/a0000000-0000-4000-8000-000000000002.pdf` | 2 | 76.656 |

SHA-256 do geral nesta execução:
`fd226f6a6b50e2c2b10a64af575a2a999541ba98ffcb716795e8ac990d435e34`.
SHA-256 do individual nesta execução:
`ec9e43a11802e559e91dbfcbc474f85f5ccf2876a6f1ac0ab4fe8d85491f99d7`.
Ambos foram recuperados byte a byte iguais aos PDFs enviados, com MIME
application/pdf e metadados sha256/pages coerentes. Os .txt ao lado dos
PDFs registram os valores da execução corrente; os hashes podem variar
entre gerações devido aos metadados do PDF.

O conteúdo textual e a presença das imagens foram verificados por teste.
Esta etapa não mudou o layout nem substitui sua aprovação visual. Os
objetos de teste são descartados junto com o container, e as cópias locais
ficam em target/reports. Armazenamento validado com a massa sintética;
ativação e integração ponta a ponta permanecem para a próxima etapa.

## Cliente HTTP T51 — escopo autorizado

Implementar RestClient dedicado às duas rotas internas do OpenAPI, com URL
base, API key e timeouts externos. Reutilizar SessionReportData e
ParticipantReportData, validando estrutura, campos obrigatórios e IDs
da sessão/participação antes de devolver os dados. Não ativar o consumidor.

A chave X-API-Key é aplicada somente aos GETs internos deste cliente.
Redirecionamentos e retries HTTP automáticos ficam desabilitados. Exceções
expõem somente categoria e status HTTP, sem chave, corpo ou causa bruta.
Separar falhas transitórias, autorização, recurso inexistente e contrato.
Essa classificação não altera as três entregas e esperas do RabbitMQ.

Validar rotas, cabeçalho, mapeamento, IDs, chave recusada, 404, 5xx, timeout
e respostas incompatíveis em servidor HTTP local com dados sintéticos.
A autenticação e os dados da T51 real continuam pendentes de integração.

### Implementação e referências do cliente HTTP

Consultados no develop do argos-backend:

- [OpenAPI](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/openapi/openapi.json),
  blob `6d5a8fba44892a83cf0be3ce42d10b3e331767dd`: GET geral e individual,
  X-API-Key, HTTP 200/401/404, campos obrigatórios e enums dos payloads.
- [InternalDtos.java](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/application/src/main/java/br/edu/argos/contract/internal/InternalDtos.java),
  blob `3b24d64359a8c00d392d26a144c31a5e504a23f6`: correspondência dos
  records, nomes snake_case e campos opcionais; o arquivo ainda identifica
  essa estrutura como proposta da T51.

Arquivos desta etapa:

- `pom.xml`: spring-web 7.0.10 e httpclient5 5.6.5, versões resolvidas pelo
  Maven e gerenciadas pelo parent, sem fixar versões paralelas.
- `src/main/java/br/edu/argos/report/backend/ReportApiConfiguration.java`:
  configuração externa por REPORT_API_BASE_URL, REPORT_API_KEY,
  REPORT_API_CONNECT_TIMEOUT_MS e REPORT_API_READ_TIMEOUT_MS. A URL é a
  origem HTTP/HTTPS, sem credenciais, caminho, query ou fragmento. Timeouts
  positivos em milissegundos. A chave fica fora do record/toString.
- `src/main/java/br/edu/argos/report/backend/ReportDataClient.java`:
  RestClient privado sobre Apache HttpClient 5, somente dois métodos que
  recebem UUIDs e constroem as rotas fixas. Timeout de conexão/pool e de
  resposta/leitura, incluindo corpo. O chamador fecha o cliente com
  try-with-resources. Não registra logs nem disponibiliza URLs arbitrárias.
- `src/main/java/br/edu/argos/report/backend/ReportDataValidation.java`:
  valida campos obrigatórios, arrays, boolean late_entry, datas ISO,
  enums, vínculos de alertas e chaves de evidência. Confere session.id no
  geral e no individual e participant.participation_id no individual.
  Campos opcionais podem faltar; campos adicionais são tolerados para
  compatibilidade aditiva. Os DTOs compartilhados permanecem inalterados.
- `src/main/java/br/edu/argos/report/backend/ReportDataException.java`:
  categorias TRANSIENT (transporte/timeout, 408/429 e 5xx), AUTHORIZATION
  (401/403), NOT_FOUND (404) e CONTRACT (payload/IDs/MIME/status inesperado).
  Só conserva categoria e status, sem corpo, cabeçalhos ou causas brutas.
- `src/test/java/br/edu/argos/report/ReportDataClientTest.java`:
  HttpServer do JDK em 127.0.0.1, porta aleatória, chave sintética e massas
  existentes. Sem mock de RestClient nem backend implantado.
- README: configuração, uso, reprodução e limites da validação.

Foi usado [RestClient.exchange](https://docs.spring.io/spring-framework/reference/integration/rest-clients.html)
para tratar status diretamente, sem criar as exceções HTTP padrão que
carregam o corpo remoto. O transporte desabilita retries automáticos,
redirecionamentos e cookies. A chave é adicionada somente às requisições
internas deste cliente, sem interceptor/header global. Não habilitar logs
de wire/headers ao integrar um backend de logging na aplicação.

### Evidência com servidor HTTP local

ReportDataClientTest executou **22 casos**, contando as parametrizações:

- GET geral e individual com rota exata, X-API-Key, Accept application/json,
  igualdade completa com os DTOs das fixtures, datas, evidências, timeline,
  participantes e dois computadores no individual.
- 401/403 classificados como autorização; 404 distinto nas duas rotas;
  500/502/503/408/429 como transitórios.
- Timeout antes dos cabeçalhos e durante o corpo, além de conexão recusada,
  classificados como transitórios. Os testes de timeout usam leitura de
  150 ms e limite externo de 3 s; não exercitam timeout de conexão a um
  destino real nem a latência da T51 implantada.
- Sessão divergente nas duas respostas, participação divergente no
  individual e participant_id de alerta incompatível rejeitados.
- JSON malformado, null, raiz incorreta, conteúdo após o JSON, ausência/null
  de campos obrigatórios, boolean ausente/textual, enum inválido, tipos
  numéricos indevidos, data/UUID inválidos e timeline sem data rejeitados.
  MIME text/html rejeitado; campo adicional compatível aceito.
- 301/302/307/308 não seguidos. Outro RestClient, consultando /public,
  não recebe X-API-Key. Cada erro HTTP testado resulta em uma única
  requisição por invocação, sem retentativa ou redirecionamento.
- Mensagens e stack traces de exceção não contêm chave sintética nem
  marcador de corpo privado; causas e exceções suprimidas ausentes.
  Erro de configuração também não expõe o valor informado.

Comandos executados:

```powershell
.\mvnw.cmd -B -ntp dependency:resolve "-DincludeArtifactIds=spring-web,httpclient5"
.\mvnw.cmd -B -ntp spotless:apply test "-Dtest=ReportDataClientTest"
.\mvnw.cmd -B -ntp clean verify
```

Resolução de dependências: BUILD SUCCESS, exit 0. Teste direcionado:
BUILD SUCCESS, exit 0, 22 testes aprovados, nenhum ignorado, em 21,715 s
(4,006 s na classe HTTP).

Esta evidência valida o cliente HTTP com payloads sintéticos e os estados
do servidor de teste. Não comprova a autenticação efetiva da T51, seus
dados relacionais, o tratamento de sessões/participações inexistentes ou
de outra sessão pela API real, nem sua operação no Compose. Esses pontos
precisam ser repetidos contra a T51 integrada antes da ativação.

O cliente não altera a política do pedido: são três entregas controladas
pelo RabbitMQ, com as esperas existentes. A categoria da falha é somente
diagnóstica neste passo; não introduz descarte antecipado nem retries HTTP
adicionais. Consumidor e mensageria permanecem inalterados e desativados.
Consulta de PDF existente, coordenação entre instâncias e recuperação de
failed continuam pendentes. A T48 e os casos ponta a ponta não estão concluídos.

### Resultado final do cliente HTTP — 04/12/2026

`.\mvnw.cmd -B -ntp clean verify`: **BUILD SUCCESS**, exit 0, finalizado
às 21:02:25 -03:00. O Maven registrou 26:00 min de tempo total nesta
execução (1.427 s na classe do PDF geral); isso não é evidência de desempenho
do serviço. Log completo: `%TEMP%/argos-report-t48-http-verify.log`.

- **52 testes aprovados**, zero falhas, erros ou ignorados: 22 HTTP local,
  7 PDF geral, 6 PDF individual, 7 unitários de transporte, 4 RabbitMQ real
  e 6 MinIO real. ReportDataClientTest levou 1,354 s nesta execução.
- Spotless conferiu 28 arquivos Java, todos formatados. Checkstyle:
  zero violações. Enforcer: Java/Maven aprovados.
- Jasper compilou os dois modelos. Os quatro PDFs de regressão foram
  regenerados em target/reports: geral local/MinIO com 76.182 bytes e
  individual local/MinIO com 76.656 bytes.
- JaCoCo analisou 27 classes e gerou HTML/XML em target/site/jacoco:
  605/636 linhas, 197/280 ramos e 84/86 métodos cobertos. O POM continua
  sem limiar mínimo de cobertura.
- JAR contém as classes do cliente e os dois .jasper; o servidor HTTP
  de teste não foi empacotado.
- `git diff --check`: sem erros. A comparação do diff preparado binário
  com a captura inicial confirmou igualdade exata. Os hashes de
  .idea/misc.xml, dos DTOs e de todas as classes de mensageria também
  permaneceram iguais. As alterações locais anteriores foram preservadas.
  Branch feat/gerar-relatorios; nenhum stage, commit, push ou PR.

Etapa encerrada com o cliente HTTP validado contra servidor local.
A confirmação com a T51 real e a ativação do fluxo completo ficam pendentes.

## Processador integrado — escopo autorizado

Adicionar DefaultReportProcessor implementando ReportProcessor: selecionar
ReportDataClient e renderizador pelos tipos general/individual, resolver
JPEGs no S3 pela storage_key e retornar StoredReport após persistir o PDF.
O consumidor existente continua responsável por processing, ready, failed,
publisher confirms, ack e reentregas. Conectar os componentes somente nos
testes; não registrar bean nem ativar o consumidor na aplicação.

Usar os estados vigentes: received/received_late exigem JPEG existente e
íntegro; pending (ainda não recebido), not_received (prazo encerrado) e
inconsistent (hash divergente) não fornecem imagem ao modelo. Uma evidência
declarada recebida com objeto ausente causa falha propagada ao consumidor.

Validar RabbitMQ/MinIO reais em Testcontainers, com versões, provisionamento
e permissões T08 já usados, e HTTP local com JSON T51. Enfileirar geral e
individual; comprovar processing enquanto a resposta HTTP ainda está
bloqueada, persistência antes de ready e metadados iguais ao objeto. Cobrir
os estados sem imagem e recebido ausente, sem ready, até failed e DLQ.

### Implementação e estados de evidência

Criado `src/main/java/br/edu/argos/report/DefaultReportProcessor.java`.
O processador recebe ReportDataClient e S3ReportStorage; mantém os dois
renderizadores existentes e seleciona o fluxo pelo type do pedido. Para
general, consulta a sessão e resolve as evidências de alerts; para individual,
consulta session_id/participation_id e resolve as evidências de timeline.
O S3 valida cada JPEG disponível, e o processador usa o .jasper já compilado
para renderizar e persistir o PDF. Não publica estados, não confirma
mensagens e não intercepta erros para convertê-los em sucesso sem imagem.

ReportProcessor recebeu apenas atualização de Javadoc para registrar a
pendência de idempotência. Consumidor, publicador, cliente HTTP, adaptador
S3 e renderizadores mantêm o comportamento anterior. Nenhuma dependência
foi adicionada. README foi atualizado para refletir o processador existente
e a ligação exclusiva em teste.

Estados reconfirmados no
[OpenAPI do backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/openapi/openapi.json)
(blob `6d5a8fba44892a83cf0be3ce42d10b3e331767dd`) e no
[contrato de evidências da Infra](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/contratos/evidencias.md)
(blob `249d1c9f967483096ea32c9c8041e290c4851a76`):

| Estado | Significado e uso no relatório |
| --- | --- |
| pending | Print declarado, ainda não recebido; PDF sem imagem |
| received | Arquivo recebido com hash correspondente; JPEG obrigatório |
| received_late | Recebido no prazo extra após encerramento; JPEG obrigatório |
| inconsistent | Hash divergente do evento; imagem não incluída |
| not_received | Prazo extra encerrado sem recebimento; PDF sem imagem |

O método ReportEvidence.available e o adaptador S3 já implementavam essa
distinção e foram reutilizados. O geral conserva o texto “Sem evidência
disponível” para os estados sem imagem; o individual mostra o estado da
referência. Não se acrescentou novo estado nem mudou o layout.

### Cenários do teste de fluxo

Adicionados em src/test/java/br/edu/argos/report:

- `ReportFlowEnvironment.java`: RabbitMQ 3.13.7-management-alpine,
  MinIO RELEASE.2025-09-06T17-38-46Z e mc RELEASE.2024-10-29T15-34-59Z,
  com as mesmas fixtures, provisionamento e permissões T08 já conferidos.
  Reutiliza MinioTestImages para o build. Identidades administrativas
  sintéticas ficam só no teste; processador/publicador usam as identidades
  restritas de Relatórios.
- `ReportFlowTest.java`: instancia o processador real e o conecta ao
  container existente somente na configuração de teste. HttpServer em
  loopback/porta aleatória devolve as massas T51, valida o header e registra
  apenas caminho/autorização, sem chave ou payload em logs.

São dez casos, contando as parametrizações:

1. Dois casos de sucesso, com received e received_late. Cada caso enfileira
   um pedido geral e um individual. O servidor segura cada resposta HTTP;
   o teste recebe processing, confirma ausência do PDF/ready e só então
   libera os dados para geração. Confere a rota e o ID correto, texto dos
   participantes, duas máquinas no individual, imagem e duas páginas.
   Após ready, baixa o objeto com a identidade observadora e compara
   report_id, storage_key, SHA-256, pages, metadados S3 e application/pdf.
   Depois de parar o listener, as filas de entrada/DLQ estão vazias,
   comprovando a confirmação das entregas concluídas.
2. Seis casos sem imagem: pending, not_received e inconsistent, tanto no
   geral quanto no individual. A referência aponta para chave inexistente,
   mas a ausência é compatível com o estado informado: os PDFs são gerados
   sem imagem e ready é publicado. Isso distingue esses estados de um
   objeto ausente declarado como recebido.
3. Dois casos de falha: geral com received e individual com received_late,
   ambos com objeto ausente. O processador real propaga a falha; observam-se
   três processing, três consultas HTTP, failed e mensagem original na DLQ
   com x-death.reason=delivery_limit. Não há ready nem PDF persistido.
   O consumidor usa as esperas reais e a contagem do broker, sem republicar.

Os cenários não usam processador controlado ou mock de HTTP/S3/Jasper/AMQP:
o cliente HTTP conversa com o servidor local, os dados dele são sintéticos
e o broker/armazenamento são reais. A API T51 implantada não é executada.
As verificações isoladas de falha de publisher confirm e retorno não
roteado continuam nos testes existentes de transporte.

Os PDFs recuperados ficam em target/reports/*-flow-received.pdf e
*-flow-received_late.pdf; os arquivos *-ready.json correspondentes contêm
as mensagens realmente recebidas. Os casos de falha gravam evidência em
target/flow/general-missing.txt e individual-missing.txt.

Esta é evidência integrada parcial de CT-086/CT-087, RPT-001/RPT-002,
RPT-004/RPT-005/RPT-008 e MQ-006/MQ-009/MQ-012. O consumo, processamento,
armazenamento e publicação foram unidos no teste; dados/autenticação reais
da T51, registro e notificação na API/dashboard, reprocessamento, concorrência
e Compose real continuam pendentes. Consulta autorizada do PDF existente,
coordenação por report_id e recuperação de failed não confirmado seguem
abertas. Não há ativação do consumidor na aplicação nem garantia de
idempotência nesta etapa.

### Comandos executados — processador

```powershell
.\mvnw.cmd -B -ntp spotless:apply test "-Dtest=ReportFlowTest"
.\mvnw.cmd -B -ntp clean verify
```

A execução direcionada terminou com BUILD SUCCESS, exit 0: dez casos
aprovados, zero falhas/erros/ignorados, 123,3 s em ReportFlowTest e 2 min
29 s no Maven. Log: `%TEMP%/argos-report-t48-flow-test.log`.

A execução completa de `.\mvnw.cmd -B -ntp clean verify` terminou com
BUILD SUCCESS, exit 0, em 2026-12-04 às 21:52:46 -03:00. Foram executados
62 testes, sem falhas, erros ou testes ignorados:

| Classe | Casos executados |
| --- | ---: |
| GeneralReportRendererTest | 7 |
| IndividualReportRendererTest | 6 |
| RabbitTransportTest | 4 |
| TransportUnitTest | 7 |
| MinioStorageTest | 6 |
| ReportDataClientTest | 22 |
| ReportFlowTest | 10 |

ReportFlowTest levou 96,58 s nessa execução e usou os containers reais;
nenhum teste foi dispensado por falta de Docker. O Maven registrou 19 min
27 s no total (RabbitTransportTest: 1025 s); esse tempo de ambiente não
constitui validação de desempenho. Log completo:
`%TEMP%/argos-report-t48-flow-verify.log`.

Spotless conferiu 31 arquivos, todos formatados; Checkstyle registrou zero
violações; Enforcer aprovou Java/Maven. JaCoCo gerou o relatório de 28
classes em target/site/jacoco/index.html: 625/656 linhas e 208/283 branches
cobertas. O build compilou os dois JRXML. A inspeção do JAR com
System.IO.Compression.ZipFile confirmou DefaultReportProcessor.class,
reports/general-report.jasper e reports/individual-report.jasper, sem
ReportFlowTest/ReportFlowEnvironment. O comando `jar` não estava no PATH;
a inspeção foi concluída pela API ZIP do .NET.

O log ainda apresenta os avisos já existentes de providers de logging
Log4j/SLF4J ausentes; não impediram a execução. O aviso de failed não
confirmado apareceu nos testes negativos de transporte, conforme a
pendência de recuperação já registrada.

Resultados recuperados do MinIO para o cenário received:

| Pedido | report_id | PDF local | Páginas / imagens |
| --- | --- | --- | --- |
| Geral | 3d64f011-911d-365a-b093-759af0e7e172 | target/reports/general-flow-received.pdf | 2 / 1 |
| Individual | 4bb90bbd-f919-385c-8d87-f28c2c1f19b4 | target/reports/individual-flow-received.pdf | 2 / 1 |

Ambos chegaram a ready após persistência, na chave
relatorios/10000000-0000-4000-8000-000000000001/{report_id}.pdf.
SHA-256 do geral:
`b3e2cee6883c6233da88d93044a8720f8a9c4de8a6959d3eef3cfe96d694e4b6`;
do individual:
`8ecdaf32278c7cd65b916500a5d6a953f867bf931909d7044beb769c8251b50d`.
Esses valores pertencem a esta execução; os testes calculam o hash dos
bytes recuperados e o comparam com ready e os metadados, sem fixar hash
de PDF entre execuções. Os dois PDFs received_late também passaram.

Os seis casos sem imagem chegaram a ready. Nos dois casos de JPEG recebido
ausente houve três processing, failed e DLQ por delivery_limit, sem ready
nem objeto PDF. Os arquivos target/flow/*-missing.txt registram o resultado.
Permanece necessária a validação com T51 e Compose reais antes de ativar
o consumidor, além das pendências de idempotência/recuperação acima.

Revisão final: branch feat/gerar-relatorios; git diff --check sem erros;
git diff --cached --binary idêntico à captura inicial. A exclusão preparada
da T03, a movimentação preparada da T40 e .idea/misc.xml foram preservadas.
Não houve stage, commit, push ou PR. As novas evidências foram acrescentadas
à spec, preservando seu conteúdo anterior.

## Resiliência e métricas — escopo autorizado

Aplicar circuit breakers independentes às chamadas T51 e MinIO, sem novas
tentativas automáticas, preservando os timeouts e as três entregas RabbitMQ.
Expor métricas pelo Actuator/Prometheus, mantendo o consumidor desativado.
A issue #1 e o registro de decisões da Infra foram consultados novamente;
0312-Q10 mantém duração e tamanho exclusivamente nas métricas.

### Implementação

- POM: resilience4j-circuitbreaker 2.3.0, spring-boot-starter-webmvc,
  spring-boot-starter-actuator e micrometer-registry-prometheus. A versão
  Resilience4j foi resolvida com dependency:get antes de fixá-la; Boot e
  Micrometer seguem o parent 4.1.2. Integração programática, sem starter
  Resilience4j de outra geração do Spring Boot, AOP, Retry ou TimeLimiter.
- ReportCircuits: circuitos report-api e report-minio. Janela de 10 chamadas,
  mínimo 5, falhas >=50%, espera de 30 s aberto, 2 provas em half-open.
  O primeiro acesso após a espera inicia a prova; chamadas bem-sucedidas
  lentas não abrem o circuito. Construtores aceitam configuração explícita
  para compartilhar circuitos e controlar relógio/limiares nos testes.
- ReportDataClient: circuito envolvendo chamada, mapeamento e validação;
  somente Kind.TRANSIENT conta como falha. HTTP 408/429/5xx e transporte/
  timeout são transitórios. Autorização, 404 e contrato inválido são
  propagados e ignorados nas estatísticas do circuito.
- S3ReportStorage: mesmo circuito para GET de JPEG e PUT de PDF. Conta
  HTTP 408/429/5xx, timeout do SDK e SdkClientException causada por I/O.
  403/404/demais erros são propagados sem contribuir para abertura.
  Validações de JPEG/hash/PDF ficam fora da operação de rede protegida.
- S3StorageConfiguration: maxAttempts=1 explícito, removendo as tentativas
  internas padrão do SDK. Mantidos apiCallTimeout=30 s e
  apiCallAttemptTimeout=10 s. O HTTP já desativava retries e mantém seus
  timeouts externos. Circuito aberto lança CallNotPermittedException ao
  consumidor; não altera sua lógica de status/ack/nack/espera/DLQ.
- ReportMetrics e DefaultReportProcessor: registram por tentativa do
  processador, preservando a exceção original para o consumidor.
- ReportApplication/application.properties: aplicação web para Actuator,
  com health/prometheus expostos e bean ReportMetrics no MeterRegistry Boot.
  Não há bean do processador, cliente HTTP/S3 ou listener de geração.
  A composição do consumidor continua exclusiva dos testes.

Os clientes/circuitos devem durar a vida da instância; recriá-los por
pedido descartaria o histórico. A configuração inicial dos circuitos é
uma política local desta etapa, não uma mudança no contrato de tentativas.

### Semântica das métricas e nomes Prometheus

| Micrometer | Série Prometheus | Momento |
| --- | --- | --- |
| argos.reports.stored | argos_reports_stored_total | Após upload concluído |
| argos.reports.processing.failures | argos_reports_processing_failures_total | Cada exceção que sai do processador, inclusive circuito aberto |
| argos.reports.generation | argos_reports_generation_seconds_count / _sum / _max | Cada tentativa, desde antes da consulta T51 até terminar o upload ou falhar |
| argos.reports.pdf.size | argos_reports_pdf_size_bytes_count / _sum / _max | Bytes do PDF cujo upload terminou com sucesso |

Rótulos limitados a type=general|individual; duração também usa
outcome=success|failure. Sem IDs, chaves S3, nomes, erros ou segredos.
As séries dos dois tipos são registradas inicialmente em zero. Os máximos
são de janela do Micrometer; count/sum acumulam no processo.

Três falhas do mesmo pedido contam como três falhas e três durações,
inclusive se uma delas é rejeitada pelo circuito. Mensagem inválida antes
de entrar no processador, publicação de estados e espera de 5/15 s não
entram nessas métricas. Gravação conta antes da publicação de ready; se
ready falhar depois, o upload continua contado. Um novo upload na reentrega
conta novamente: não se afirma contagem de relatórios únicos enquanto a
idempotência está pendente. Tamanho/duração não entram em ReportStatus.

Referências técnicas consultadas:
[Resilience4j CircuitBreaker](https://resilience4j.readme.io/docs/circuitbreaker)
e [Spring Boot Actuator Metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html).
Os comandos para iniciar somente a aplicação de observabilidade e obter
/actuator/prometheus estão no README.

### Verificações previstas e evidências

ReportCircuitsTest usa HTTP local com o cliente RestClient e o SDK S3 reais
para forçar indisponibilidade, timeout e respostas 4xx, contar requisições
sem retries e testar os circuitos. Recuperação usa relógio controlado,
passando por OPEN/HALF_OPEN/CLOSED; prova que API e MinIO são independentes
e que GET/PUT compartilham o circuito do armazenamento.

ReportFlowTest mantém RabbitMQ/MinIO reais com permissões T08 e HTTP local
T51. Inicia ReportApplication em loopback/porta aleatória, confere ausência
de listener no contexto da aplicação e fornece seu ReportMetrics ao
processador montado apenas em teste. Após cada cenário consulta o endpoint
Prometheus HTTP e compara com os uploads, bytes e tentativas observados.
As respostas ficam em target/metrics/*.prom. A contagem por três entregas
é verificada nos casos de JPEG recebido ausente; os eventos continuam com
os campos exatos do contrato, sem tamanho/duração.

Comandos executados e resultados finais estão registrados abaixo.
Continuam pendentes Compose/T51 reais, idempotência, coordenação
entre instâncias e recuperação de failed não confirmado. Esta etapa não
ativa o consumidor nem conclui a T48.

### Ajustes observados durante a validação

`dependency:get -Dartifact=io.github.resilience4j:resilience4j-circuitbreaker:2.3.0`
passou (exit 0) antes da edição do POM; `spotless:apply compile` também passou.
O primeiro teste direcionado executou 27 casos: os 10 de fluxo/Prometheus
passaram e houve uma expectativa incorreta no teste de circuito. Na janela
de duas chamadas com limiar 50%, um sucesso seguido de uma falha já abre
o circuito; a expectativa foi corrigida sem mudar a política de produção.
Log: `%TEMP%/argos-resilience-tests.log`.

A primeira execução de clean verify parou em testCompile porque
SimpleMeterRegistry não implementa AutoCloseable; o teste passou a chamar
close em finally. Log: `%TEMP%/argos-resilience-verify.log`.

A execução seguinte aprovou os 19 testes de circuitos, mas encontrou
NoHttpResponseException em uma sequência de sondagens negativas da política
MinIO, no ListObjectsV2 depois de HEAD/GET negados, com SDK Attempt Count=1.
MinioStorageTest passou a usar um cliente restrito novo para cada sondagem
de permissão. Cada operação é enviada uma única vez e continua exigindo
S3Exception/403; não se aceita falha de transporte como prova de permissão
negada, nem se reintroduz retry. Os clientes do adaptador/processador seguem
compartilhados. O caso HEAD/GET de PDF existente ainda é apenas sondagem
de teste: a política T08 não autoriza essas operações na aplicação.
Log dessa execução: `%TEMP%/argos-resilience-verify-final.log`.

### Resultado final — resiliência e métricas

Após os ajustes de teste, executados:

```powershell
.\mvnw.cmd -B -ntp spotless:apply
.\mvnw.cmd -B -ntp clean verify
```

BUILD SUCCESS, exit 0, concluído em 2026-12-04 às 23:14:13 -03:00.
Log: `%TEMP%/argos-resilience-verified.log`. Foram 81 testes, zero falhas,
erros ou ignorados:

| Classe | Casos |
| --- | ---: |
| GeneralReportRendererTest | 7 |
| IndividualReportRendererTest | 6 |
| RabbitTransportTest | 4 |
| TransportUnitTest | 7 |
| MinioStorageTest | 6 |
| ReportCircuitsTest | 19 |
| ReportDataClientTest | 22 |
| ReportFlowTest | 10 |

Os containers RabbitMQ e MinIO realmente rodaram. ReportCircuitsTest
levou 23,03 s e verificou também conexão recusada e três falhas no
processador com apenas duas chamadas à API (a terceira recusada pelo
circuito), sem upload nem tamanho contabilizado. ReportFlowTest conferiu
o endpoint HTTP Prometheus real nos dez cenários. O tempo total registrado
pelo Maven foi 16 min 19 s, com 815,1 s em ReportFlowTest; esses tempos
incluem esperas do ambiente e não são evidência de desempenho.

Spotless conferiu 35 arquivos sem ajustes pendentes; Checkstyle registrou
zero violações; Enforcer aprovou Java/Maven. JaCoCo analisou 32 classes:
719/755 linhas e 227/307 branches cobertas. Relatório em
target/site/jacoco/index.html. As dependências efetivamente carregadas
incluem Resilience4j 2.3.0, Actuator 4.1.2 e Micrometer/Prometheus 1.17.2.
O JAR contém os dois .jasper, application.properties e as classes novas.

Nomes completos observados nas respostas de /actuator/prometheus:

```text
argos_reports_stored_total
argos_reports_processing_failures_total
argos_reports_generation_seconds_count
argos_reports_generation_seconds_sum
argos_reports_generation_seconds_max
argos_reports_pdf_size_bytes_count
argos_reports_pdf_size_bytes_sum
argos_reports_pdf_size_bytes_max
```

O arquivo target/metrics/missing-individual.prom, obtido após o último
cenário, registra por tipo: 5 PDFs gravados, 5 amostras de tamanho,
5 durações de sucesso, 3 falhas e 3 durações de falha. Soma dos bytes:
general=276693 e individual=279622. O teste compara os incrementos com
os bytes realmente recuperados do MinIO e exige duração positiva para
as tentativas executadas. As métricas não contêm IDs/chaves/credenciais.
Os dez arquivos .prom preservam as respostas do endpoint em cada cenário.

Geral e individual com received/received_late chegaram a ready com os
campos exatos do contrato; os quatro PDFs continuam em
target/reports/*-flow-received*.pdf. Nos dois casos de objeto recebido
ausente houve três falhas contabilizadas, failed e DLQ, sem ready/PDF.
Isso mantém a evidência sintética parcial de CT-086/CT-087 e RPT-008;
não substitui T51/Compose reais, coordenação/idempotência nem recuperação
de failed não confirmado. O consumidor permanece desativado na aplicação.

Arquivos desta etapa: pom.xml, README.md, esta spec, DefaultReportProcessor,
ReportDataClient, S3ReportStorage, S3StorageConfiguration, ReportApplication,
ReportCircuits, ReportMetrics, application.properties, ReportCircuitsTest,
ReportFlowTest e MinioStorageTest. Nenhum modelo ou contrato RabbitMQ foi
alterado. git diff --check sem erros; índice preservado com a exclusão da
T03 e a movimentação da T40; .idea/misc.xml mantém o SHA-256 inicial.
Sem stage, commit, push ou PR.

## Massa sintética reproduzível de 50 participantes — escopo autorizado

Preparar massa local reutilizável na T39, gerar geral e individual e validar
conteúdo/vínculos. Consumidor permanece desativado; não executar k6 nem
comparação entre 1 e 3 instâncias nesta etapa.

A [issue argos-infra #19](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/19)
foi consultada, inclusive comentários (nenhum). Ela exige solicitação pela
API, consulta até ready, professor autenticado por argos-dashboard via
Authorization Code + PKCE, massa de 50 e medição de escala. O backend
develop consultado está em 941d42140365b2d968ef041253c238f83be81100; a Infra,
em 2aa412b0dbdcbe53a626cf546c7047bc655c0a11. OpenAPI, InternalController,
RelationalFixtures e provisionamento/política MinIO T08 foram conferidos.

### Arquivos e composição da massa

- src/test/java/br/edu/argos/report/Mass50Fixture.java: fonte determinística
  dos eventos, participantes, imagens, manifesto e projeções T51. Reutiliza
  os DTOs e a sessão/tipo de alerta dos fixtures atuais, sem alterar estes.
- Mass50FixtureServer.java, no mesmo diretório: servidor HTTP de teste em
  loopback, com X-API-Key, rotas exatas para a sessão/participações geradas,
  sem corpos/chaves em logs. Não é uma implementação/importação da T51 real.
- Mass50ReportTest.java: reprodução byte a byte dos 133 arquivos, validação
  das 51 respostas pelo ReportDataClient, vínculos/tempos/sequências, conteúdo
  dos PDFs e associação de cada imagem ao seu alerta.
- MinioStorageTest.java: acrescentado um caso usando o provisionamento
  existente, carga dos 80 objetos com identidade de teste e processamento
  geral/individual com cliente HTTP real, servidor local e MinIO real.
- scripts/Load-Mass50Evidence.ps1: valida todos os hashes/chaves antes de
  escrever usando mc, identidade de Evidências e política atual T08. Tem
  modo ValidateOnly; não provisiona buckets, não elimina objetos e não
  importa dados na API.
- README.md e docs/testing/mass50.md: reprodução, carga, limitações e
  dependências da T39. POM, fontes de produção, modelos e consumidor intactos.

Versão `argos-t48-mass50-v1`; sessão finalizada por deadline em
2026-12-04T15:00:00Z. UUIDs derivados de nomes UTF-8 fixos; datas baseadas
na sessão do fixture e deslocamentos constantes. Não há relógio, sorteio
ou fontes de sistema no gerador de imagens. Os JPEGs são padrões sintéticos
480 × 270 com marcador de oito bits exclusivo por captura.

| Conteúdo | Quantidade |
| --- | ---: |
| Participantes / participações encerradas | 50 / 50 |
| Computadores / conexões | 100 / 100 |
| Registros comuns / alertas | 200 / 80 |
| Eventos totais / JPEGs | 280 / 80 |
| Participações com alerta / sem alerta | 40 / 10 |
| Respostas gerais / individuais | 1 / 50 |

Todos os alertas têm estado received e JPEG correspondente. Cada
participação usa duas máquinas em intervalos distintos. As projeções
general/individual derivam dos mesmos eventos; source-events.json mantém
também os vínculos de conexão e a sequência que não são campos próprios
de TimelineEntry. O manifesto inclui todos os participation_ids, as
chaves/arquivos/SHA-256 dos JPEGs, eventos/evidências associados e contagens.

Sessão: `ec5bebb5-394b-30c3-ad01-2f4f3f2ff82a`.
Representante Sintético 001: `f7a98de6-1eba-32da-b810-d7f144ef0d7d`.
Diretório: target/fixtures/mass50, contendo session-report-data.json,
individual/{participation_id}.json, source-events.json, manifest.json e
evidence/{storage_key}. JPEGs e JSONs são reproduzíveis; hashes dos PDFs
podem variar por metadados de criação. Preserve JDK/ImageIO e a versão do
gerador para reprodução binária da massa.

### Carga da API real e reutilização na T39

Não foi encontrado importador dessa massa no backend ou na Infra.
RelationalFixtures é auxiliar package-private de testes JDBC, com IDs
aleatórios; as migrações criam o DER/catálogo. InternalController continua
devolvendo exemplos estáticos. Logo, copiar JSON ou carregar somente MinIO
não faz a API real devolver os dados gerados.

O guia docs/testing/mass50.md registra o que falta: carregador transacional
de teste no backend preservando os IDs, população de usuarios, preset/
blacklist/sessão/participacoes/conexoes/eventos/evidencias, conversão dos
enums e definição dos campos obrigatórios ausentes das projeções (subject,
hash da máquina/código, aceite, SO/conta, versões e assinaturas). Também
faltam vínculo do professor autenticado/propriedade da sessão, consultas
T51 reais com API key e integração T27 antes do fluxo k6 pela API.
O namespace deve ser isolado e colisões com dados alheios devem ser recusadas.
Nenhum SQL de produção ou alteração nos repositórios vizinhos foi criado.

Para JPEGs, reutiliza-se mc/provisionamento T08 com a credencial de
Evidências, PutObject em argos-evidence/sessoes/*; Relatórios só faz leitura.
O teste automatizado reutiliza a identidade administrativa isolada já
existente no Testcontainers para semear e observar; ela não entra na
aplicação. Carga em Compose real não foi executada. LOAD-007/MQ-013 e k6
com 1/3 instâncias continuam pertencendo à T39.

### Comandos e verificação inicial

```powershell
.\mvnw.cmd -B -ntp spotless:apply test "-Dtest=Mass50ReportTest"
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Load-Mass50Evidence.ps1 -ValidateOnly
.\mvnw.cmd -B -ntp clean verify
```

O primeiro teste identificou que o JPEG exportado no PDF não mantém pixels
idênticos à imagem decodificada de entrada. A verificação passou a exigir
marcador exclusivo, mesmas dimensões, diferença média de canais RGB menor
que 6/255 e IDs corretos no texto imediatamente acima da imagem. Isso
tolera a compressão sem aceitar troca de imagem entre alertas. Hashes dos
arquivos da massa continuam comparados exatamente. Os três testes locais
passaram após o ajuste (BUILD SUCCESS, exit 0, 12,56 s de testes).
Log: %TEMP%/argos-mass50-tests-final.log.

ValidateOnly conferiu os 80 JPEGs. A invocação direta de .ps1 foi bloqueada
pela política de execução local; usou-se Bypass somente no processo filho,
sem mudar a política persistente. O upload via mc no Compose não foi
executado; a carga real em MinIO será evidenciada pelo teste automatizado.

Resultado local: geral com 43 páginas/80 imagens; individual representativo
com 3 páginas/2 imagens. Foram inspecionados visualmente os PNGs das páginas
1 e 4 do geral e 2 do individual: texto legível e imagens proporcionais,
sem cortes aparentes nessas amostras. Não se afirma inspeção manual das
43 páginas; a associação das 80 imagens é verificada automaticamente.
Os caminhos e o resultado final de clean verify estão registrados abaixo.

### Resultado final — massa de 50

`.\mvnw.cmd -B -ntp clean verify`: BUILD SUCCESS, exit 0, concluído em
2026-12-04 às 23:46:51 -03:00, tempo total Maven 5 min 39 s.
Log: `%TEMP%/argos-mass50-verify.log`.

| Classe | Testes executados |
| --- | ---: |
| GeneralReportRendererTest | 7 |
| IndividualReportRendererTest | 6 |
| Mass50ReportTest | 3 |
| RabbitTransportTest | 4 |
| TransportUnitTest | 7 |
| MinioStorageTest | 7 |
| ReportCircuitsTest | 19 |
| ReportDataClientTest | 22 |
| ReportFlowTest | 10 |
| Total | 85 |

Zero falhas, erros ou ignorados. Mass50ReportTest levou 7,293 s nesta
execução; MinioStorageTest, agora com o caso da massa de 50, levou 19,05 s.
RabbitMQ/MinIO realmente rodaram em Testcontainers. O novo caso semeou
80 JPEGs, consultou T51 via HTTP local e gravou/recuperou geral e individual
pelo processador, conferindo chave, MIME, conteúdo, SHA-256 e páginas.
Não representa ensaio de desempenho nem carga na API real.

Spotless conferiu 38 arquivos sem ajustes pendentes; Checkstyle teve zero
violações; Enforcer aprovou Java/Maven. JaCoCo analisou 32 classes, com
721/755 linhas e 227/307 branches cobertas. Os dois JRXML foram compilados
no build; o JAR contém os dois .jasper, sem geradores, servidor ou massa
de teste. Nenhuma dependência nova foi necessária.

| Artefato | Resultado |
| --- | --- |
| target/fixtures/mass50/manifest.json | Sessão, 50 participation_ids, contagens e 80 chaves/hashes/vínculos |
| target/fixtures/mass50/session-report-data.json | Geral T51 com 50 participantes e 80 alertas |
| target/fixtures/mass50/individual/*.json | 50 respostas individuais da mesma fonte |
| target/fixtures/mass50/source-events.json | 280 eventos com conexões/sequências |
| target/fixtures/mass50/evidence/sessoes/... | 80 JPEGs distintos, todos com SHA-256 conferido |
| target/reports/general-report-50.pdf | 43 páginas, 50 participantes, 80 imagens associadas aos alertas certos |
| target/reports/individual-report-50.pdf | 3 páginas, 2 imagens, somente a participação representativa, eventos ordenados e duas máquinas |
| target/reports/general-report-50-minio.pdf | Geral recuperado do MinIO de teste |
| target/reports/individual-report-50-minio.pdf | Individual recuperado do MinIO de teste |
| target/reports/mass50-results.txt | Contagens, páginas e SHA-256 dos PDFs locais |
| target/reports/mass50-general-page-1.png / mass50-general-page-4.png / mass50-individual-page-2.png | Amostras para inspeção visual |

O manifesto desta versão tem SHA-256
`f67a98d7d0f9eaac39394abfd688c6cb35588dda7ab6c0e18d3fcabd6e65e315`.
O diretório contém 133 arquivos, reproduzidos com igualdade binária em uma
segunda geração. Os PDFs locais desta execução têm hashes:
geral `1040ae1edd1ac3952d14a14030aa9ea122c67905f3237af26ff6807d6f426b6f`;
individual `04ce02d057bdc1fff4d5034643971ac7425ed0629198f68f8248c5fa533172dd`.

Evidência sintética ampliada de CT-086/CT-087 e entrega da massa T48 para
reuso na T39. O guia de carga explicita o importador/T51/T27 pendentes e
os comandos existentes de MinIO; não declara LOAD-007/MQ-013 aprovados.
Consumidor desativado, nenhum k6 ou --scale executado. Branch preservada,
git diff --check sem erros, diff preparado idêntico ao início, exclusão
T03/movimentação T40 e .idea/misc.xml intactos. Sem stage, commit, push ou PR.

## R4 — redução dos pixels das evidências — 2026-12-05

Inspeção do fluxo: S3ReportStorage.readJpeg lê os bytes originais, confere
SHA-256, assinatura JPEG e decodificação. resolveImages entrega BufferedImage
ao processador, que chama o renderizador geral ou individual. Antes desta
correção os renderizadores entregavam esses pixels integralmente ao Jasper.
Os dois JRXML usam uma área de 515 × 170 pontos com scaleImage=RetainShape:
isso ajustava a exibição, sem reduzir a imagem incorporada ao PDF.

Medição anterior à alteração, com EvidenceImageTest e PDFBox nos XObjects:
JPEG sintético de 2560 × 1440 pixels permaneceu com 2560 × 1440 no PDF geral
e no individual. O teste direcionado passou com código do Wrapper 0.

EvidenceImages.fit agora é compartilhado pelos dois renderizadores, antes
de preencher os modelos compilados. O limite é ceil(515 × 150 / 72) = 1073
pixels: largura útil em pontos convertida para 150 dpi, preservando detalhes
em vez de confundir pontos do PDF com pixels. Interpolação bicúbica, altura
proporcional arredondada e nenhuma ampliação ou modificação da imagem de
entrada. Imagens com largura até 1073 são reutilizadas sem transformação.
O Jasper continua ajustando a exibição proporcionalmente à altura disponível;
JRXML, paginação e contratos permanecem inalterados.

Dimensões medidas após a correção:

| Imagem | Original | Incorporada no geral | Incorporada no individual |
| --- | --- | --- | --- |
| JPEG R4 | 2560 × 1440 | 1073 × 604 | 1073 × 604 |
| Fixture existente | 960 × 540 | 960 × 540 | 960 × 540 |

Teste adicional preserva uma imagem pequena de 320 × 180 sem cópia e verifica
redução de retrato 1440 × 2560 para 1073 × 1908. A validação do SHA-256
permanece sobre o JPEG original, antes de qualquer transformação. O teste
MinIO resizingValidatedLargeJpegLeavesMinioOriginalUnchanged verifica leitura
de um JPEG grande, rejeição de hash incorreto, redução em memória e preservação
dos bytes, SHA-256 e versionId do objeto original. Não há escrita na evidência.

Artefatos reproduzíveis: target/reports/r4/original.jpg, general.pdf,
individual.pdf, general-evidence.png e individual-evidence.png. Inspeção visual
das páginas rasterizadas a 150 dpi: linhas sintéticas legíveis, imagem
proporcional e sem cortes aparentes, associada ao alerta de Ana no geral e
ao evento process_started no individual. Essa inspeção cobre a massa
sintética; não estabelece legibilidade de todo possível print real.

Consumidor continua desativado. Esta etapa se limita à R4; recuperação
durável, coordenação e integrações reais da T48 permanecem pendentes.

### Validação da R4

Comandos executados no PowerShell:

```powershell
.\mvnw.cmd -B -ntp test '-Dtest=EvidenceImageTest' '-Dspotless.skip=true'
# Medição anterior à redução: BUILD SUCCESS, Wrapper 0.
.\mvnw.cmd -B -ntp spotless:apply
.\mvnw.cmd -B -ntp clean verify > r4-verify.log 2>&1
$r4VerifyExit = $LASTEXITCODE
Set-Content -Path r4-wrapper-exit.txt -Value $r4VerifyExit
```

O código do Wrapper foi capturado imediatamente após cada clean verify.
A primeira execução terminou com código 1, 89 testes e uma falha em
ReportFlowTest.receivedButMissingJpegFailsWithoutReady[2]: mensagem de status
ausente. Esse caso levou 1184 segundos; houve também perda de conexão do
ambiente de execução no intervalo. A causa dessa interrupção não foi
estabelecida. Os testes da R4 passaram nessa execução.

Repetição completa sem alterações no código: BUILD SUCCESS em 04:29 min,
Wrapper **0**, 89 testes, zero falhas, erros ou ignorados. EvidenceImageTest:
2; GeneralReportRendererTest: 7; IndividualReportRendererTest: 6;
MinioStorageTest: 8; RabbitTransportTest: 4; ReportFlowTest: 10. Spotless:
40 arquivos limpos; Checkstyle: zero violações; JaCoCo: relatório gerado
em target/site/jacoco, 33 classes analisadas.

Logs preservados em target/r4-baseline.log, target/r4-format.log,
target/r4-verify-first.log e target/r4-verify.log. Códigos capturados em
target/r4-wrapper-exit-first.txt (1) e target/r4-wrapper-exit.txt (0).
Índice preservado com a exclusão T03 e a movimentação T40; nenhuma operação
de stage, commit ou push. Alterações anteriores mantidas.

## Correção da issue #13 — `failed` antes e depois da reserva — 2026-12-07

[Issue #13](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/13),
achada no teste manual da T27 do backend com o `main` em `efc14d9`. Com o
MinIO parado, o `HeadObject` que antecede a reserva lançava
`SdkClientException` nas três entregas. A mensagem ia para
`api.relatorios.gerar.dlq` sem `failed` em `api.relatorios.concluidos`, e o
relatório ficava `pending` na API. O mesmo acontecia quando a falha vinha
depois da concessão da reserva e fora do Jasper.

Fontes: `MQ-RT-17`/`MQ-RT-18`, `0412-espera`, `0612-reservas`, `API-R-02` e
`022-P-02` no registro de decisões do argos-infra (PR #56), e o header
`receipt` em `docs/contracts/messaging.md` do backend. Segundo a `022-P-02`,
a API aceita `failed` sem `receipt` enquanto a reserva não começou a
finalizar nem concluiu. O contrato com a API não muda: o `POST .../failed`
continua recebendo a concessão, o `delivery_count` e o erro.

**Comportamento.** Em `ReservedReportGeneration`, nas entregas 0 e 1 nada
muda: a exceção chega ao consumidor, que espera 5 s ou 15 s e faz nack
(`0412-espera`). Na entrega 2 (`MQ-RT-18`), o resultado depende de onde a
falha ocorre. Nos três casos abaixo, a reserva ocupada, perdida ou com
finalização iniciada continua voltando à aquisição, e a
`InterruptedException` continua sendo relançada.

1. **Antes da reserva.** Falha no HEAD anterior à reserva ou ao adquiri-la:
   API indisponível, rejeição que não seja de reserva ocupada ou perdida, ou
   resposta de aquisição inválida. O serviço publica `failed` com o erro fixo
   "Não foi possível gerar o relatório.", sem `receipt`, e devolve a entrega
   com nack (`failWithoutReceipt`). O broker manda a mensagem para a DLQ por
   `delivery_limit`.
2. **Com a reserva concedida, antes da finalização.** Vale para tudo entre a
   concessão e o `start` aceito pela API: o HEAD do começo do `finish`, a
   conferência de que o PDF continua visível, o `verifyDefinitive` do PDF já
   existente, a renderização, o `lease.renew()`, o `stage` e o próprio
   `api.start`. O serviço chama `api.failed` com a concessão renovada,
   `delivery_count` 2 e o erro fixo, publica o `failed` com o recibo
   devolvido no header `receipt` e faz nack. A falha do Jasper já seguia esse
   caminho, que agora fica num único método (`failBeforeFinalization`) para
   todos os erros dessa fase. Quando o próprio `api.failed` falha, valem os
   ajustes da revisão descritos abaixo. O `failed` pode
   chegar depois de `processing`, o que é válido porque o estado só anda
   para frente (`API-R-02`). Só a falha do Jasper conta na métrica de falha
   de geração, como antes.
3. **Com a finalização iniciada.** Depois do `start` aceito, ou quando a
   aquisição devolve uma finalização registrada: conferência da finalização
   devolvida, `readTemporary`, `create`, `reconcile`, `verifyDefinitive` do
   definitivo e `api.ready`. Nenhum `failed` é publicado, e o comportamento
   foi mantido: na entrega 2, nack e DLQ sem status. Iniciar a finalização e
   autorizar `failed` são decisões exclusivas sob o mesmo bloqueio. A API
   recusaria o `failed` com recibo (`finalization_started`) e o sem recibo
   (`022-P-02`). A referência temporária e os metadados ficam registrados na
   reserva, e pela `0612-reservas` uma nova titular retoma a finalização e
   pode concluir `ready`.

**Ajustes da revisão: falha do próprio `api.failed`.** A API só aceita
`failed` sem recibo se a reserva não começou a finalizar e não tem recibo
gravado (`ApplyReportCompletionUseCase.checkReceipt`, `022-P-02`); fora
disso, a mensagem vai para `api.relatorios.concluidos.dlq` e o relatório não
muda. Pela spec `reserva-geracao-relatorio.md` do backend, repetir a
autorização com o mesmo conteúdo e a mesma concessão devolve o mesmo
resultado; depois de um `failed` autorizado, a aquisição devolve `concluded`
com a conclusão; e a tentativa vigente com a concessão válida recebe a mesma
concessão. Com isso, dois casos da primeira versão deixavam o relatório
errado, e a correção os trata assim:

1. **Resposta perdida do `api.failed`** (indisponibilidade ou erro de
   transporte, não `Rejected`). A API podia ter gravado o `failed` e o
   recibo; o `failed` sem recibo seria recusado, e o relatório ficaria
   `pending`, o mesmo sintoma da issue #13. Agora:
   - o serviço guarda a prova devolvida por `lease.renew()` e repete o
     `api.failed` uma vez com o mesmo conteúdo e a mesma prova, como o
     `acquire` já fazia com a resposta perdida;
   - se a repetição também falhar, faz uma única aquisição com a mesma
     tentativa (`reconcileFailed`). Se ela devolver `concluded`, publica essa
     conclusão com o recibo dela, pelo mesmo `publishConcluded` do laço
     principal;
   - se a aquisição falhar ou devolver a concessão (o `failed` não foi
     gravado), publica `failed` sem recibo, como antes, e libera essa
     concessão com um `ReportLease`, para não prender a reserva até expirar;
   - no máximo uma repetição do `failed` e uma aquisição, sem laço enquanto
     a API oscila. Uma falha da própria renovação antes do `failed` segue o
     mesmo caminho da conferência.
   - Dois casos de borda: se a aquisição de conferência devolver a reserva
     ocupada por outra titular, o serviço volta à aquisição, pelo mesmo
     motivo do ajuste 2. Se ela devolver uma finalização registrada (um
     `start` gravado com a resposta perdida), nada é publicado, como no
     caso 3, porque a API recusaria o `failed`.
2. **Concessão perdida no `api.failed`.** Com `reservation_lost` no
   `api.failed` (ou no `lease.renew()` antes dele), outra instância pode
   estar com a reserva e gerando o relatório. O `failed` sem recibo faria a
   API marcá-lo `failed` antes da hora, e o `ready` da outra seria ignorado.
   Agora o `reservation_lost` é tratado como o `finalization_started`: a
   exceção volta ao laço do `process`, que adquire de novo. Se ninguém
   estiver com a reserva, o serviço recebe uma concessão nova, falha de novo
   (com o MinIO ainda fora) e publica `failed` com recibo. Se outra
   instância estiver com ela, a aquisição espera a reserva ocupada (pelo
   `Retry-After`) até receber `concluded`, e o serviço publica a conclusão
   da outra. Outra rejeição do `api.failed` (por exemplo, `401`) continua
   publicando `failed` sem recibo, sem repetir.

O contrato e as rotas da API não mudam.

Esta seção substitui, no fluxo com reserva, a frase "Ao atingir o limite,
a entrega vai à DLQ sem `failed`" da seção de 05/12 sobre o HeadObject, nos
casos 1 e 2.

**HEAD antes da reserva.** Mantido. Adquirir a reserva antes do HEAD não
resolveria o caso, porque a própria aquisição pode falhar (API fora) e
continuaria sem `failed`. A publicação sem recibo na última entrega é
necessária de qualquer forma e cobre os dois pontos. Manter a ordem
preserva a dupla consulta da `0612-reservas` descrita acima (antes e depois
da concessão), que detecta o PDF que deixa de ser visível durante a
aquisição. A API decide pelo estado da reserva: se outra instância já
começou a finalizar, o `failed` sem recibo é recusado; se o relatório já
está `ready`, a mensagem é ignorada (`API-R-02`).

**Testes.**

- `ReservationFailureUnitTest` (caso 1): storage com conexão recusada no
  HEAD, API de reserva com 503 e com 401. Para `x-delivery-count` ausente, 0
  e 1: espera de 5 s ou 15 s, nack e nenhuma publicação. Para 2: `failed`
  sem `receipt`, com o erro fixo, e nack. Com o storage fora, a API de
  reserva não é chamada.
- `GrantedReservationFailureUnitTest` (casos 2 e 3, cinco testes): API de
  reserva sintética num `HttpServer` local, que concede, renova, registra a
  finalização e autoriza `failed`, e `S3Client` sintético que recusa a
  conexão a partir de uma operação.
  - HEAD dentro do `finish`: com `x-delivery-count` ausente, 0 e 1, espera
    e nack, nada publicado e nenhum `failed` pedido. Com 2, `failed` com o
    recibo devolvido pela API e nack, `delivery_count` 2, sem renderização
    nem finalização.
  - `stage`: com 0 e 1, `processing`, espera e nack. Com 2, `processing`,
    `failed` com recibo e nack.
  - `api.failed` sempre com 503, para a falha no HEAD e no `stage`: uma
    repetição e uma aquisição extra. Com a aquisição em 503 ou devolvendo a
    concessão, `failed` sem `receipt` e nack; a concessão devolvida é
    liberada.
  - `api.failed` com 401: `failed` sem `receipt`, sem repetição nem
    aquisição extra.
  - Resposta do `failed` perdida e repetição com 200: `failed` com o recibo
    gravado, as duas chamadas com a mesma prova e sem renovação entre elas.
  - As duas respostas do `failed` perdidas: a aquisição devolve `concluded`
    e sai `failed` com esse recibo.
  - `api.failed` sem resposta e aquisição com finalização registrada: nada
    é publicado.
  - `reservation_lost` no `api.failed`: a nova aquisição concede outra
    concessão, a falha se repete e sai `failed` com recibo; ou a aquisição
    espera a reserva ocupada e recebe `concluded` de outra titular, e sai a
    conclusão dela.
  - Leitura temporária falhando depois do `start`: na entrega 0, espera e
    nack. Na 2, só `processing` e nack, sem chamada a `failed`.
- `ReportFlowTest.stoppedMinioBeforeReservationPublishesFailedWithoutReceiptOnLastDelivery`
  (caso 1): RabbitMQ quorum real em Testcontainers. O MinIO sobe a partir da
  mesma imagem de teste e é parado antes do pedido. As três entregas são
  reais. O único status publicado é `failed`, sem header `receipt`, depois
  de 20.072 ms nesta rodada, ou seja, após as esperas de 5 s e 15 s. A
  mensagem original vai para a DLQ com motivo `delivery_limit`. Não há
  chamada à API de reserva nem à T51, nem renderização. Resumo em
  `target/flow/minio-stopped-before-reservation.txt`.
- `ReportFlowTest.stoppedMinioAfterGrantPublishesAuthorizedFailedOnLastDelivery`
  (caso 2): RabbitMQ quorum e MinIO reais. O cliente S3 passa por um relay
  TCP local (`TcpRelay`), parado quando a API de reserva recebe o `acquire`:
  ele fecha as conexões abertas e recusa as novas. O MinIO compartilhado com
  os outros testes não para. A mensagem chega com `x-delivery-count` 2,
  depois de dois nacks do observador, como no teste do recibo `failed`. O
  único status é `failed`, com o header `receipt` igual ao recibo da
  conclusão na API. A mensagem vai para a DLQ por `delivery_limit`. As ações
  na API são `acquire, renew, failed, release`, sem finalização, sem T51 e
  sem renderização, e nenhum PDF é gravado. Resumo em
  `target/flow/minio-stopped-after-grant.txt`.
- Antes de cada correção, os testes novos falharam. No caso 1, o de
  integração falhou com "Mensagem esperada ausente em
  api.relatorios.concluidos", e os três unitários falharam na entrega 2. No
  caso 2, com o código de produção do `0c2b884`, quatro dos cinco unitários
  falharam: `[nack]` em vez de `[failed, nack]`, e `[processing, nack]` em
  vez de `[processing, failed, nack]`. O de integração falhou com a mesma
  mensagem. O teste do caso 3 já passava, porque o comportamento foi
  mantido. Nos ajustes da revisão, com o código de produção do `40215db`,
  seis dos dez unitários falharam: os novos de resposta perdida, de
  concessão perdida e de finalização registrada, e o de API sempre fora
  (uma só tentativa em vez de duas). Os quatro de comportamento mantido,
  entre eles o do `401`, passaram.

**Teste manual (Compose).** 07/12/2026, das 16:00 às 16:05.

- **Ambiente:**
  - Compose local do argos-infra (`fc4a1df`), com PostgreSQL, RabbitMQ, MinIO e Keycloak.
  - API da T27 (`feat/relatorios-na-api`, `f810d56`) em `127.0.0.1:8080`, com o profile `local` e as chaves internas geradas na hora.
  - O argos-report desta branch (`211816b`) em `127.0.0.1:8090`, com `ARGOS_REPORT_CONSUMER_ENABLED=true` e as credenciais de Relatórios do Compose.
- **Pedidos:** relatório geral da sessão sintética "Prova manual T27", pela rota pública, com token real do Keycloak (`professor-a`, code + PKCE).
- **Como o MinIO cai:** o report falou com a API por um proxy HTTP local, fora do repositório. O proxy encaminha todas as chamadas à API real e, conforme o cenário, roda `docker stop` no contêiner do MinIO logo depois da resposta do `acquire` ou do `start`. No `release`, religa o MinIO.
- **Entregas:** as três são reais, com as esperas de 5 s e 15 s. O report foi reiniciado entre os cenários, para zerar o circuito do MinIO.

| Cenário | Caso | Resultado | Reserva | DLQ |
| --- | --- | --- | --- | --- |
| A. Controle, sem falha | — | `pending` → `processing` → `ready` em 3,0 s. Download `200`, 35121 bytes, SHA-256 conferido. | recibo e finalização | nenhuma |
| B. MinIO parado antes do pedido | 1 | `failed` em 20,2 s, com o erro fixo. Nenhuma chamada à reserva. | sem linha | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |
| C. MinIO parado depois de cada concessão | 2 | `failed` em 22,5 s. Na terceira entrega, `renew` e `failed` com `200`. O `failed` com recibo foi aplicado. | recibo com o erro, sem finalização | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |
| D. Como C, com o `POST /failed` respondendo `503` no proxy | 2, autorização falha | `failed` em 22,3 s, publicado sem recibo ("Falha sem recibo na última tentativa (Unavailable)") e aceito pela API. | sem conclusão | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |
| E. MinIO parado depois do `start`, só na primeira entrega | 3, retomada | `pending` → `processing` → `ready` em 7,8 s. A segunda entrega retomou a finalização sem novo `start` nem renderização. Download confere. | recibo e finalização | nenhuma |
| F. MinIO parado depois do `start` e de cada aquisição que retoma a finalização | 3 | O relatório fica `processing`. Nenhuma chamada a `failed` e nenhum `failed` publicado. | finalização sem recibo | `gerar.dlq` por `delivery_limit` |

Todos os cenários deram o resultado esperado. F confirma a limitação abaixo.

No log da API não houve erro nem conclusão recusada. Depois de uma conclusão, a API responde `409` ao `release`, e o report ignora essa resposta, como antes desta correção.

**Teste manual dos ajustes da revisão (Compose).** 07/12/2026, das 16:26 às 16:30, no mesmo ambiente, com o argos-report em `ef06fa4`. O MinIO cai depois de cada concessão, como no cenário C. O proxy ganhou a variante em que o `POST /failed` chega à API, mas a resposta ao report vira `503`.

| Cenário | Resultado | Reserva | DLQ |
| --- | --- | --- | --- |
| A2. Controle, sem falha | `ready` em 3,3 s. Download com SHA-256 conferido. | recibo e finalização | nenhuma |
| G1. Resposta do primeiro `POST /failed` perdida | `failed` em 22,5 s. A repetição, sem renovação entre as duas chamadas, devolveu o recibo gravado, e o `failed` saiu com ele. A API aplicou. | recibo com o erro, sem finalização | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |
| G2. Respostas dos dois `POST /failed` perdidas | `failed` em 22,7 s. A aquisição de conferência devolveu `concluded`, e o `failed` saiu com esse recibo. A API aplicou. | recibo com o erro, sem finalização | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |
| D2. `POST /failed` com `503` sem chegar à API (repetição do D) | `failed` em 22,7 s, sem recibo, depois de uma repetição e uma aquisição, que devolveu a concessão e a liberou (`release` `204`). A API aplicou, porque a reserva não tinha recibo nem finalização. | sem conclusão | `gerar.dlq` por `delivery_limit`; nada em `concluidos.dlq` |

Os quatro cenários deram o resultado esperado. No log da API não houve erro nem conclusão recusada. Antes do ajuste 1, o G1 e o G2 terminariam com `failed` sem recibo recusado pela API e o relatório `pending`.

**Validação.**

```bash
./mvnw -B -ntp spotless:apply
./mvnw -B -ntp clean verify
```

Com os ajustes da revisão (`ef06fa4`): BUILD SUCCESS em 03:56 min, código
de saída 0. Foram **114 testes** sem falhas, erros ou ignorados, entre eles
`ReportFlowTest` com 18 casos, `ReservationFailureUnitTest` com 3,
`GrantedReservationFailureUnitTest` com 10 e `TransportUnitTest` com 9. Spotless verificou 51 arquivos, Checkstyle
registrou zero violações e JaCoCo analisou 48 classes.

**Limitações.**

- Neste ambiente Linux não há buildx, e o `MinioTestImages` exige BuildKit.
  O build usou, só no `PATH` da execução, um wrapper fora do repositório
  que roda `docker build` com o builder clássico e `--network host`. O
  Dockerfile e os alvos não mudaram. No CI o build segue com BuildKit.
- No caso 3, a mensagem esgotada vai para a DLQ sem status, e o relatório
  fica `pending` ou `processing` até que a finalização registrada seja
  retomada. Pela spec de reserva do backend, a recuperação automática
  depois de esgotar as entregas continua sendo uma decisão separada. Até lá,
  a retomada depende de uma nova entrega do pedido. O cenário F do teste
  manual deixou um relatório sintético `processando` no banco local `argos`.
- Se a API ficar fora no `failed`, na repetição e na aquisição de
  conferência, o `failed` sai sem recibo. Se a API tiver gravado o `failed`
  nesse meio-tempo, ela o recusa, e o relatório fica `pending` até um novo
  pedido. São três falhas seguidas da API na mesma entrega; o limite evita
  laço enquanto ela oscila.
- No teste manual, a queda do MinIO no ponto exato foi provocada pelo proxy
  local com `docker stop`. A API, o RabbitMQ, o MinIO e o Keycloak eram os
  reais. O `503` dos cenários D e D2 e as respostas perdidas de G1 e G2
  foram simulados pelo proxy, que nesses dois últimos encaminhou o `failed`
  à API real.
- Se o `failed` autorizado não for confirmado pelo broker na entrega 2, vale
  a pendência já registrada no README: a entrega vai para a DLQ, e a
  conclusão fica autorizada na reserva sem ser notificada.
