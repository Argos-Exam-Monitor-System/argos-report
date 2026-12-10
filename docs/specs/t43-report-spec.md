# SPEC — T43-report: ADR e guia do Serviço de Relatórios

- **Issue** [argos-report #5](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/5)
- **Base** `a861df5`, com a T48 e a T41 integradas.
- **Estado** documentação preparada e validada localmente. Revisão do ADR pelo Nathan e revisão do PR pendentes.

## Objetivo

Registrar a justificativa arquitetural do Serviço de Relatórios separado e permitir que outro desenvolvedor configure, execute e teste o serviço pelo README.

## Escopo e limites

- Criar um ADR numerado com contexto, decisão já registrada no projeto, alternativas examinadas, consequências, riscos e referências.
- Atualizar o README para distinguir aplicação local, consumidor integrado e testes. Identificar o comportamento implementado, as evidências de validação e as integrações pendentes.
- Preservar os itens já concluídos na issue. O README e o `AGENTS.md` já apontam para `argos-infra/docs/project`. O `AGENTS.md` já registra a regra de tentativas definida por `MQ-RT-18` e `0412-espera`.
- Manter a entrega documental. Código, contratos, diagrama C4, workflows, provisionamento e testes permanecem fora do escopo. Carga da T39 e aceite do fluxo público da T27 também ficam fora.

## Dependências, contratos e decisões confirmadas

A issue não declara dependência formal. O guia usa a implementação da T48, as rotas internas da T51, o provisionamento da T08 e o Compose atual da Infra. A T41 fornece o comando e a evidência da execução opcional de mutação.

Os contratos referenciados são a API HTTP interna de dados e reserva, as mensagens `api.relatorios.gerar` e `api.relatorios.concluidos` e os buckets S3 de evidências, finalização temporária e PDFs definitivos. `PL-D1`, RNF-16 e RNF-35 fundamentam o worker separado. `BCK-B5` e `0612-chaves-internas` definem o acesso pela API interna com duas chaves de finalidades distintas. A leitura direta do PostgreSQL mostrada no C4 é uma divergência já registrada na arquitetura. O ganho da escala independente pertence ao LOAD-007 (RNF-36/T39). [Decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md) · [Arquitetura](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/arquitetura/README.md) · [Plano de testes](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/testes/plano-de-testes.md)

## Aceitação e verificação

| Critério | Como verificar |
| --- | --- |
| ADR fundamentado | Conferir contexto, alternativas e consequências com `PL-D1`, RNF-16, RNF-35 e a implementação. Conferir a referência a `BCK-B5` e o registro da divergência do C4. |
| Configuração reproduzível | Comparar variáveis, aliases, valores padrão e condição de ativação com `ReportConsumerConfiguration`, `application.properties`, `pom.xml` e `compose.prod.yaml`. Usar marcadores para segredos. |
| Execução e testes reproduzíveis | Rodar os testes dos renderizadores, empacotar o JAR, iniciar em porta local com consumidor desativado e consultar Health e Prometheus. Rodar `clean verify` com Docker e conferir Spotless, Checkstyle, Surefire e JaCoCo. |
| Evidências e limitações identificáveis | Conferir os links para T48, T41 e guia da massa. Distinguir PDF sintético, Testcontainers, teste manual em Compose e carga da T39. Identificar o alcance do aceite integrado e as pendências. |
| Entrega pronta para revisão | Conferir o diff com `git diff --check` e revisar somente README, ADR e esta SPEC. Registrar as verificações realizadas e as pendentes. |
| Revisões da issue | Registrar o parecer do Nathan sobre o ADR e a revisão por outro colaborador no PR. O parecer está pendente. |

## Verificações previstas

```powershell
.\mvnw.cmd -B -ntp "-Dtest=GeneralReportRendererTest,IndividualReportRendererTest" test
.\mvnw.cmd -B -ntp -DskipTests package
java -jar target/argos-report-0.0.1-SNAPSHOT.jar --argos.report.consumer.enabled=false --server.address=127.0.0.1 --server.port=8083
# Em outro terminal, consultar os endpoints enquanto o JAR estiver ativo.
curl.exe --noproxy '*' -fsS http://127.0.0.1:8083/actuator/health
curl.exe --noproxy '*' -fsS http://127.0.0.1:8083/actuator/prometheus
# Encerrar o JAR antes de executar o clean.
.\mvnw.cmd -B -ntp clean verify
git diff --check
```

O Compose integrado e o PIT são referências de uso do guia. Os resultados anteriores estão nas SPECs da [T48](t48-report-spec.md) e da [T41](t41-report-spec.md). Esta revisão documental deixa o aceite da T27, o LOAD-007, a recuperação da publicação de `failed` sem confirmação e a limpeza do bucket temporário sob as respectivas tarefas.

## Evidências da T43

Validação local em Windows com Java 21.0.12, Docker Engine 29.7.2 e Docker Compose 5.4.0.

| Comando ou revisão | Resultado |
| --- | --- |
| Maven Wrapper com `-Dtest=GeneralReportRendererTest,IndividualReportRendererTest` | 17 testes, zero falhas, erros ou ignorados. |
| Maven Wrapper com `-DskipTests package` | `BUILD SUCCESS`. O JAR contém `general-report.jasper` e `individual-report.jasper` em `BOOT-INF/classes/reports/`. |
| JAR em `127.0.0.1:8083` com o consumidor desativado | O JAR iniciou e foi encerrado após a verificação. A sondagem inicial com cmdlets do PowerShell não confirmou os endpoints no prazo. Com `curl.exe`, Health retornou `UP` e Prometheus retornou as séries `argos_reports_generated_total` de `general` e `individual`. |
| `docker compose --env-file <arquivo-vazio> -f compose.yaml -f compose.prod.yaml --profile relatorios config --no-interpolate --services` | A configuração da Infra lista `report` no perfil `relatorios`. A checagem usou as fontes locais, sem ler segredos ou iniciar a stack. |
| Links e conteúdo do guia | Os links locais e suas âncoras foram conferidos. A tabela de configuração foi comparada com o código e o Compose atual. |
| Primeira execução de `clean verify` | 116 testes, uma falha de espera em `ReportFlowTest.receivedButMissingJpegFailsWithoutReady` no cenário individual. O log de energia do Windows registrou entrada em espera às 15:05:32 e saída às 15:14:03 durante o teste. A execução completa foi repetida para verificar a ocorrência. |
| Segunda execução de `clean verify` | `BUILD SUCCESS` em 5 min 45 s. 116 testes, zero falhas, erros ou ignorados. A falha anterior não se reproduziu. Spotless e Checkstyle passaram, e o JaCoCo gerou HTML e XML. |
| `git diff --check` e revisão do escopo | A checagem passou. O diff inclui o README, o ADR e esta SPEC. Código, contratos, infraestrutura, CI e `AGENTS.md` foram preservados. |

As evidências de Compose integrado do consumidor, CA-03, MQ-013 e RPT-009 são as da T48. O Compose integrado, o PIT e a carga da T39 não foram reexecutados nesta revisão documental. A revisão do Nathan, a revisão externa do diff e o GitHub Actions do futuro PR seguem pendentes.
