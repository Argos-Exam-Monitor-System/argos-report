# ARGOS Report

Serviço assíncrono de geração de PDFs do ARGOS. Gera o relatório geral da sessão e o relatório individual da participação. O geral consolida participantes, alertas e evidências. O individual apresenta conexões e linha do tempo da participação. [ADR do serviço separado](docs/adr/0001-servico-de-relatorios-separado.md)

A fonte de verdade dos contratos e das decisões está em [argos-infra/docs/project](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project), conforme `0312-Q15`. Consulte o [registro de decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md), os [contratos comuns](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/contratos/README.md) e o [glossário](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/glossario.md).

## Pré-requisitos

- JDK 21. O serviço usa Spring Boot 4.1.2 e JasperReports 7.0.8.
- Maven Wrapper da raiz, que usa Maven 3.9.11. O primeiro build pode precisar de acesso à internet para baixar o Maven, os plugins e as dependências.
- Para o `clean verify` completo, Docker com contêineres Linux, Docker CLI e BuildKit. O Docker CLI e o Testcontainers devem apontar para o mesmo engine. O primeiro build das imagens MinIO de teste também precisa obter imagens-base e dependências Go.
- Docker Compose para execução integrada. A geração dos PDFs sintéticos pelos testes de renderização usa arquivos de teste e JDK, sem precisar da stack integrada.

Os exemplos usam PowerShell. Em Linux ou macOS, use `./mvnw` e `curl` no lugar de `.\mvnw.cmd` e `curl.exe`.

## Executar com o consumidor desativado

Na raiz do repositório, empacote e rode o JAR em uma porta livre:

```powershell
.\mvnw.cmd -B -ntp -DskipTests package
java -jar target/argos-report-0.0.1-SNAPSHOT.jar --argos.report.consumer.enabled=false --server.address=127.0.0.1 --server.port=8083
```

Com o JAR ativo, consulte em outro terminal:

```powershell
curl.exe --noproxy '*' -fsS http://127.0.0.1:8083/actuator/health
curl.exe --noproxy '*' -fsS http://127.0.0.1:8083/actuator/prometheus
```

O consumidor já vem desativado por padrão. Esse modo inicia a aplicação web e o Actuator sem exigir chaves do backend nem credenciais de RabbitMQ ou MinIO. Os logs do console usam o formato ECS. Use Ctrl+C no primeiro terminal para encerrar o serviço.

O Maven compila os dois modelos Jasper em `process-classes` e inclui os arquivos `.jasper` no JAR. Ao executar um teste de renderização diretamente pela IDE, rode antes `.\mvnw.cmd -B -ntp process-classes` para atualizar os modelos.

## Configurar o consumidor integrado

Defina `ARGOS_REPORT_CONSUMER_ENABLED=true` para habilitar o consumidor. Antes da ativação, disponibilize as rotas internas do backend, a topologia RabbitMQ e os buckets e políticas MinIO provisionados pela Infra. Os exemplos de endereço abaixo usam a rede do Compose. Para um JAR executado no host, informe endereços acessíveis a partir do host.

| Variável | Uso ou padrão |
| --- | --- |
| `ARGOS_API_URL` | Origem interna HTTP ou HTTPS do backend, por exemplo `http://api:8080`, sem caminho, query, fragmento ou credenciais. Use o endereço direto da API interna. Alias `REPORT_API_BASE_URL`. |
| `ARGOS_REPORT_DATA_API_KEY` | Chave das consultas T51, fornecida externamente. Alias `REPORT_API_KEY`. |
| `ARGOS_REPORT_RESERVATION_API_KEY` | Chave da reserva e da finalização. É obrigatória e deve ser distinta da chave de dados. |
| `REPORT_API_CONNECT_TIMEOUT_MS` e `REPORT_API_READ_TIMEOUT_MS` | Opcionais, em milissegundos positivos. Padrões de `4000` e `15000`, respectivamente. |
| `SPRING_RABBITMQ_HOST` e `SPRING_RABBITMQ_PORT` | Host obrigatório, por exemplo `rabbitmq`. Porta padrão `5672`. |
| `SPRING_RABBITMQ_USERNAME` e `SPRING_RABBITMQ_PASSWORD` | Identidade dedicada de Relatórios no broker e seu segredo, fornecidos externamente. |
| `MINIO_ENDPOINT` e `MINIO_REGION` | Endpoint S3 obrigatório, por exemplo `http://minio:9000`. Região padrão `us-east-1`. |
| `MINIO_ACCESS_KEY` e `MINIO_SECRET_KEY` | Identidade dedicada de Relatórios no MinIO e seu segredo. Aliases `MINIO_RELATORIOS_ACCESS_KEY` e `MINIO_RELATORIOS_SECRET_KEY`. |
| `MINIO_EVIDENCE_BUCKET` e `MINIO_REPORTS_BUCKET` | Obrigatórios. Nomes do Compose `argos-evidence` e `argos-relatorios`. |
| `MINIO_REPORTS_TEMP_BUCKET` | Opcional. Padrão `argos-relatorios-temporarios`. O bucket provisionado precisa corresponder a esse valor. |

Quando a variável principal e o alias estão preenchidos, o consumidor usa a variável principal. O Compose injeta os nomes da tabela, mapeando a identidade do RabbitMQ e a do MinIO de Relatórios a partir das variáveis da Infra. Injete os segredos no ambiente de execução. Use apenas marcadores como `<chave-local-dados>` e `<chave-local-reserva>` em documentação e exemplos.

Para rodar o JAR diretamente com as dependências integradas, carregue as variáveis da tabela no terminal, incluindo `ARGOS_REPORT_CONSUMER_ENABLED=true`, e execute:

```powershell
java -jar target/argos-report-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8083
```

O serviço `report` é definido em `compose.prod.yaml`, no perfil `relatorios`, com o consumidor ativado, sem porta publicada e com a imagem construída pela referência `REPORT_REF`. O Compose base fornece as dependências. Em um ambiente integrado já configurado, com o backend disponível, o serviço pode ser iniciado a partir do `argos-infra` com:

```sh
docker compose -f compose.yaml -f compose.prod.yaml --profile relatorios up -d report
```

Para preparar o ambiente, use os exemplos e procedimentos da [Infra](https://github.com/Argos-Exam-Monitor-System/argos-infra). A publicação de releases em `main` delega o deploy ao workflow da Infra, documentado separadamente. [Compose de produção](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/compose.prod.yaml) · [Workflow de deploy](.github/workflows/deploy.yml)

### Fluxo implementado

- O worker consome `api.relatorios.gerar` com prefetch 1 e ack manual. Publica o andamento com confirmação do broker no exchange `argos.relatorios`, chave `api.relatorios.concluidos`. A Infra provisiona a topologia.
- Os dados relacionais vêm das rotas internas da T51. O worker lê JPEGs disponíveis no MinIO, valida hash e imagem e gera o PDF com modelos e fontes empacotados. Um JPEG declarado disponível que esteja ausente é tratado como falha.
- A reserva por `report_id` coordena a geração entre instâncias. O PDF passa por uma versão no bucket temporário e por uma gravação condicional em `relatorios/{session_id}/{report_id}.pdf`. A API autoriza a conclusão e emite o recibo que o worker pode reaproveitar na reentrega.
- Na fila quorum, `x-delivery-count` ausente equivale a zero. Nas duas primeiras falhas, o consumidor espera 5 s e 15 s antes do `nack`. O broker controla a reentrega. Na última falha antes de iniciar a finalização, o fluxo tenta publicar `failed` antes do envio à DLQ. Após o início da finalização, o caminho é recuperar a finalização registrada.
- O Actuator expõe `health` e `prometheus`. As métricas cobrem geração, gravação, falhas, duração e tamanho. Os circuitos da API e do MinIO são independentes. [Detalhes e evidências da T48](docs/specs/t48-report-spec.md)

## Testar

### PDFs sintéticos

```powershell
.\mvnw.cmd -B -ntp "-Dtest=GeneralReportRendererTest,IndividualReportRendererTest" test
```

Os PDFs ficam em `target/reports/general-report-synthetic.pdf` e `target/reports/individual-report-synthetic.pdf`. As massas ficam em `src/test/resources/fixtures`. Os casos verificam conteúdo e vínculos dos PDFs geral e individual, com dados sintéticos (CT-086 e CT-087). O [guia da massa de 50 participantes](docs/testing/mass50.md) reúne os passos do cenário maior.

### Verificação completa e CI

```powershell
.\mvnw.cmd -B -ntp clean verify
```

O comando executa Enforcer, Spotless, Checkstyle, testes Surefire e integrações com RabbitMQ e MinIO via Testcontainers. `ReportDataClientTest` e `ReportFlowTest` usam HTTP local com respostas sintéticas da T51. O `ReportFlowTest` também usa RabbitMQ e MinIO reais em contêineres. Os testes constroem as imagens MinIO de teste e usam credenciais e massas sintéticas. O JaCoCo gera `target/site/jacoco/index.html` e `jacoco.xml`. O workflow roda `./mvnw -B clean verify` em PRs para `develop` e `main` e em pushes nessas branches. [Workflow de CI](.github/workflows/ci.yml)

### Execuções específicas

| Validação | Como usar |
| --- | --- |
| Compose integrado da T48 | `ReportComposeIT` roda sob demanda e semeia dados em uma stack isolada. Selecione `-Dtest=ReportComposeIT#validatesCa03AndMq013AgainstIntegratedCompose` para [CA-03 e MQ-013](docs/specs/t48-report-spec.md#validação-com-backend-e-infra-integrados--2026-12-06), ou `-Dtest=ReportComposeIT#validatesPackagedStartupAndRpt009` para [inicialização e RPT-009](docs/specs/t48-report-spec.md#evidências-do-jar-e-do-rpt-009). Siga o preparo do ambiente de cada cenário na SPEC da T48. |
| Mutação da T41 | `.\mvnw.cmd -B -ntp -Ppit clean test-compile org.pitest:pitest-maven:mutationCoverage`. A [SPEC da T41](docs/specs/t41-report-spec.md) descreve alvos, testes e resultados. |

A reprodução de RPT-009 requer o override `startup.yaml` e o arquivo de configuração `.env.t48` do ambiente isolado descrito na T48. Esses arquivos de validação ficam fora do checkout padrão. Para validar uma instalação nova, comece pelos testes sintéticos e pelo `clean verify`.

## Evidências e limites

| Situação | Evidência ou pendência |
| --- | --- |
| Conteúdo dos PDFs | CT-086 e CT-087 têm evidências sintéticas com verificação de conteúdo, ordem e associação entre captura e evento. [SPEC da T48](docs/specs/t48-report-spec.md#evidências-da-revisão) |
| Integração com dependências reais | A T48 registra a validação histórica em Compose isolado da inicialização do JAR e da geração dos pedidos que aguardaram durante a parada do worker (RPT-009). Registra também a finalização concorrente (CA-03) e a distribuição de 30 pedidos em três instâncias (MQ-013). [Inicialização e RPT-009](docs/specs/t48-report-spec.md#evidências-do-jar-e-do-rpt-009) · [CA-03 e MQ-013](docs/specs/t48-report-spec.md#comandos-e-resultados-da-rodada-integrada) |
| Fluxo público e escala | O aceite de solicitação pública, atualização de estado e download segue na T27 do backend. A comprovação de ganho de escala entre uma e três instâncias segue no LOAD-007 da T39. [Plano de testes](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/testes/plano-de-testes.md) |
| Recuperação e retenção | A recuperação de `failed` sem confirmação do broker e a limpeza de versões do bucket temporário continuam pendentes. [SPEC da T48](docs/specs/t48-report-spec.md#pendência-obrigatória-antes-de-ativar-o-consumidor-real) · [Decisão do bucket temporário](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md#evidências) |

## Contribuição

Siga as convenções do [AGENTS.md](AGENTS.md), com branch `tipo/descricao-curta`, commits com prefixo de tipo e PR para `develop` com revisão de outro colaborador. O título do PR segue `[Tipo] Verbo no infinitivo + contexto`. Preserve o modo executável e os finais de linha LF de `mvnw`.
