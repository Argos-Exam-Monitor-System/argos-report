# SPEC — T41-report: teste de mutação com PIT

**Issue:** https://github.com/Argos-Exam-Monitor-System/argos-report/issues/4  
**Status:** implementação e validação local concluídas em `test/pit-montagem-relatorios`. CI, revisão e integração pendentes.  
**Dependência:** T40-report, issue #3, concluída.  
**Base:** `b3f1c249cd988aff1f8d614d4b9bf98474da0b9d`, comum a `develop`, `origin/develop` e à branch de trabalho após `git fetch origin`. A organização das SPECs (`1a36c52`) já faz parte da base.

## Objetivo

Medir a capacidade dos testes existentes de detectar alterações na montagem dos dados dos relatórios. Produzir e preservar um relatório PIT rastreável para a T42.

## Escopo

- Configurar execução reproduzível do PIT pelo Maven Wrapper, compatível com Java 21 e os testes JUnit usados pelo projeto.
- Identificar e justificar as classes que montam os dados dos relatórios geral e individual. `GeneralReportRenderer`, `IndividualReportRenderer` e `ReportFormatting` são candidatas; confirmar suas responsabilidades e o escopo exato na análise do código. Incluir validação ou outras classes apenas se justificadas pela montagem dos dados.
- Executar os testes aplicáveis e analisar o relatório, distinguindo mutantes mortos, sobreviventes, sem cobertura, erros e timeouts. Investigar sobreviventes relevantes e propor testes adicionais quando verificarem comportamento real. Não tratar mutantes equivalentes como defeitos sem análise.
- Preservar o relatório completo de forma acessível à T42, com referência estável, junto de um resumo versionado. Definir o local adequado após conferir as convenções e as instruções da equipe; não considerar arquivos temporários em `target/` como entrega durável por si só.
- Registrar commit testado, data, versões de Java, Maven, PIT e integração JUnit, comandos, classes e testes selecionados, total de mutantes por categoria e limitações. Se houver nova medição após alterar testes ou código, identificar o commit exato da versão testada e guardar o resultado final.

## Limites

- Não alterar contratos, comportamento de produção, fluxo de mensageria, persistência ou infraestrutura para aumentar a pontuação de mutação.
- Não ampliar automaticamente o escopo para toda a aplicação ou impor porcentagem mínima: a issue não estabelece meta numérica.
- PIT e JaCoCo medem aspectos diferentes; informar ambos apenas quando pertinentes e sem tratá-los como equivalentes.
- Não presumir que testes de integração com serviços reais sejam necessários para cada mutação. Examinar os testes existentes, dependências e tempo de execução antes de selecionar os testes; registrar o que não foi coberto.
- Não tornar o PIT obrigatório em todo `verify` ou no CI sem examinar o impacto e propor uma decisão. A issue exige CI verde, mas não determina execução do PIT em cada PR.

## Critérios de aceitação e verificação

| Critério | Evidência esperada |
| --- | --- |
| PIT executado na montagem dos dados dos relatórios | Comando Maven Wrapper reproduzível, configuração e classes incluídas documentadas; execução concluída com testes efetivamente encontrados e mutantes gerados. |
| Resultado compreensível | Quantidades por categoria, sobreviventes relevantes e justificativas para exclusões, possíveis equivalências, erros ou limitações; nenhuma classificação presumida sem inspeção. |
| Relatório guardado para T42 | Relatório completo e resumo acessíveis, com localização estável e identificação do commit analisado; confirmar no destino que o relatório abre e corresponde à execução. |
| Qualidade existente preservada | `./mvnw -B clean verify` ou ` .\mvnw.cmd -B clean verify` no Windows; conferir testes, Spotless, Checkstyle e relatório JaCoCo conforme configuração do projeto. Registrar pré-requisitos e eventuais testes ignorados. |
| Integração da entrega | CI verde, PR revisado e integrado à `develop`, conforme issue. Evidenciar depois da abertura do PR. |

## Fontes e decisões

- Issue #4: PIT na montagem dos dados; guardar relatório para T42; CI verde e PR revisado.
- Issue #3: base de CI e JaCoCo já entregue.
- `argos-infra/docs/project/decisoes.md`, decisão `0312-Q15`: fonte de verdade do projeto em `argos-infra/docs/project`. Os contratos de relatórios não são alterados por esta task.
- `docs/specs/t48-report-spec.md`, `pom.xml`, renderizadores e testes existentes: base para identificar comportamento e alvos.
- A [T42](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/21) pede que o resumo de testes incorpore a medição de mutação de cada repositório. Os casos CT-086 e CT-087 foram conferidos no [Plano de Testes](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/e06fef70920430bbd4f8022363a3d6b1e58b9f7a/docs/project/testes/plano-de-testes.md). A arquitetura registra que o C4 ainda mostra leitura direta do banco. Vale `BCK-B5`, que define o uso de rotas internas da API. Essa divergência fica fora da medição local de montagem dos PDFs. [Decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/e06fef70920430bbd4f8022363a3d6b1e58b9f7a/docs/project/decisoes.md) e [arquitetura](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/e06fef70920430bbd4f8022363a3d6b1e58b9f7a/docs/project/arquitetura/README.md).

## Seleção e reprodução

| Classe mutada | Responsabilidade avaliada | Testes selecionados |
| --- | --- | --- |
| `GeneralReportRenderer` | Valida vínculos, agrupa e ordena alertas, monta linhas por participante e conta capturas no PDF geral (CT-086 / RF-45). | `GeneralReportRendererTest` |
| `IndividualReportRenderer` | Valida a participação e os vínculos entre alerta, conexão e evento; ordena computadores e linha do tempo e monta os detalhes (CT-087 / RF-46). | `IndividualReportRendererTest` |
| `ReportFormatting` e `ReportFormatting$Capture` | Monta parâmetros compartilhados. Também formata texto e datas, dimensiona imagens e preenche e exporta o PDF com Jasper. | Ambos os testes de renderizador e `EvidenceImageTest`, que verifica os JPEGs embutidos nos dois PDFs. |

O padrão por classe também inclui tipos internos. `EvidenceImages`, DTOs e validação de entrada HTTP ficam fora da mutação: os alvos são a montagem dos PDFs e a apresentação que compartilham. Os testes selecionados usam dados sintéticos e verificam conteúdo, ordem, vínculos e imagens com PDFBox. A massa de 50 participantes e os cenários com API, RabbitMQ e MinIO ficam na validação habitual, sem repetir esse fluxo a cada mutante. A checagem direta de `EvidenceImages.fit` é descoberta por pertencer a `EvidenceImageTest`, mas testa uma classe fora do recorte.

- Maven Wrapper 3.3.4 com Maven 3.9.11, JDK Oracle 21.0.12 e JasperReports 7.0.8.
- PIT 1.30.2 e `pitest-junit5-plugin` 1.2.3. O plugin pede PIT 1.19.4 ou posterior. `dependency:tree` resolveu Jupiter e JUnit Platform 6.0.3; o PIT adicionou o launcher 6.0.3. [Documentação da integração](https://github.com/pitest/pitest-junit5-plugin#versions) e [documentação Maven do PIT](https://pitest.org/quickstart/maven/).

```powershell
.\mvnw.cmd -B -ntp dependency:tree '-Dincludes=org.junit.jupiter:*,org.junit.platform:*'
.\mvnw.cmd -B -ntp '-Dtest=GeneralReportRendererTest,IndividualReportRendererTest' test
.\mvnw.cmd -B -ntp -Ppit clean test-compile org.pitest:pitest-maven:mutationCoverage
.\mvnw.cmd -B -ntp clean verify
git diff --check
```

`test-compile` passa por `process-classes`, onde o build compila os dois modelos `.jrxml`, e deixa os testes compilados para o PIT. O perfil `pit` desativa o JaCoCo nessa execução para evitar instrumentação simultânea. A saída do PIT inclui `argLine` vazio. O `clean verify` usa JaCoCo 0.8.16 e segue o mesmo ciclo do CI. No Linux e macOS, use `./mvnw`. O PIT roda sob demanda, com HTML e XML e os operadores padrão, sem meta numérica. Docker é necessário para os testes Testcontainers do `verify`. A primeira execução precisa obter as distribuições, dependências e imagens ainda ausentes do cache.

## Reforços após a revisão

| Comportamento | Regra conferida e verificação |
| --- | --- |
| Contagem de alertas por participante | O geral agrupa alertas pelo ID da participação. A banda de participante no Jasper imprime a contagem junto da matrícula. O teste exige a linha completa de cada participante com contagens `1`, `1` e `0`, além da linha com `6` alertas no cenário que ocupa várias páginas. |
| Alerta sem imagem disponível | O contrato admite alerta cuja captura ainda não saiu. O teste usa `evidence = null` tanto no alerta quanto no evento correspondente e verifica `Captura indisponível` entre a referência de auditoria desse evento e o campo `Origem`. Evidência declarada disponível com JPEG ausente continua coberta pelo teste de rejeição. |
| Legenda em evento comum | RNF-04, RN-13 e o contrato de eventos reservam captura de tela para alertas. O teste exige que `Origem` venha imediatamente após a referência de auditoria em cada registro comum, antes e depois do alerta. O Jasper possui uma banda capaz de exibir legenda quando recebe evidência em evento comum, mas essa combinação fica fora da massa válida do contrato. |

[Requisitos do ARGOS](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/e06fef70920430bbd4f8022363a3d6b1e58b9f7a/docs/project/requisitos/requisitos.md) e [contrato de eventos e integridade](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/e06fef70920430bbd4f8022363a3d6b1e58b9f7a/docs/project/contratos/eventos-e-integridade.md).

## Resultados

### Medição de 08/12/2026

O `HEAD` das três execuções foi `b3f1c249cd988aff1f8d614d4b9bf98474da0b9d`. A primeira incluiu o perfil local e os testes da base, a segunda incluiu reforços iniciais e a terceira incorporou os casos priorizados na revisão. O código de produção e os modelos Jasper vieram da base. Os hashes de `git hash-object` identificam a configuração e os testes locais da terceira execução.

| Arquivo | Hash Git na medição final |
| --- | --- |
| `pom.xml` | `3d5b0927b32c7b17f4ec33a4602ef73709433c1d` |
| `GeneralReportRendererTest.java` | `d243355d38e6bea031630ab04608463ab2a7bef1` |
| `IndividualReportRendererTest.java` | `d2b40c000031d3a63b1193424d2c53061e2416e8` |
| `EvidenceImageTest.java` | `256249e51915f1c5edaeb7bfc6f345d2094e4308` |

| Execução | Gerados | Mortos | Sobreviventes | Sem cobertura | Erros | Timeouts | Tempo PIT | Tempo Maven |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Testes da base | 81 | 62 | 18 | 1 | 0 | 0 | 1 min 46 s | 2 min 33 s |
| Reforços iniciais | 81 | 73 | 7 | 1 | 0 | 0 | 1 min 28 s | 2 min 03 s |
| Reforços após a revisão | 81 | 76 | 4 | 1 | 0 | 0 | 1 min 17 s | 1 min 44 s |

As três execuções retornaram `BUILD SUCCESS`. O PIT encontrou três classes de teste em cada uma e registrou 244, 230 e 244 execuções de métodos contra mutantes, respectivamente. Na versão final, as classes selecionadas contêm 20 métodos JUnit. O HTML lista 18 métodos distintos com cobertura dos alvos. Os dois métodos restantes verificam a leitura de JPEG corrompido e o redimensionamento por `EvidenceImages.fit`. A cobertura de linhas do recorte foi 228/274 nas três medições. Todos os outros estados do PIT tiveram zero ocorrências, inclusive `EQUIVALENT`.

| Classe | Mortos | Sobreviventes | Sem cobertura |
| --- | ---: | ---: | ---: |
| `GeneralReportRenderer` | 17 | 0 | 0 |
| `IndividualReportRenderer` | 33 | 2 | 0 |
| `ReportFormatting` | 25 | 2 | 1 |
| `ReportFormatting$Capture` | 1 | 0 | 0 |

Na segunda execução, as asserções sobre resumo, ordenação, estado da participação, dados observados e dimensões de impressão derrubaram 11 sobreviventes da base. A comparação dos XMLs da segunda e da terceira mostrou três mudanças de `SURVIVED` para `KILLED`.

| Mutante | Teste que o detectou na terceira execução |
| --- | --- |
| `GeneralReportRenderer:70`, índice `212` | `repeatsParticipantContextWhenAlertCapturesContinue`, que verifica a linha com seis alertas. O caso de geração geral também verifica linhas com um e zero alertas. |
| `IndividualReportRenderer:139`, índice `579` | `showsUnavailableCaptureOnTheAlertAndOmitsCaptionsOnCommonEvents`, que verifica a legenda no alerta sem captura. |
| `IndividualReportRenderer:139`, índice `581` | O mesmo teste verifica que os registros comuns vizinhos ficam sem legenda. |

### Mutantes restantes

| Local | Resultado da inspeção |
| --- | --- |
| `IndividualReportRenderer:119` | Inverter a categoria da linha altera a banda e o destaque no Jasper. As asserções de texto, imagem e ordem aceitam o PDF com essa troca. |
| `IndividualReportRenderer:144` | A troca entre `Servidor` e `Cliente` sobrevive porque os testes não verificam a origem impressa. |
| `ReportFormatting:106` | A presença ou ausência da data de análise carece de asserção. A condição invertida pode inserir `Analisado em Não informado UTC` em dados sem revisão. |
| `ReportFormatting:122` | A condição invertida pode trocar um encerramento conhecido pelo texto padrão. Os testes verificam as datas e ainda deixam passar a alteração do motivo. |
| `ReportFormatting:125` | Sem cobertura. As massas selecionadas usam tipos de encerramento reconhecidos, sem executar o ramo padrão que distingue sessão em andamento de encerramento não informado. |

O resultado cobre os operadores padrão do PIT e o recorte descrito na seleção. Os efeitos descritos acima indicam lacunas nas asserções. Pelo tempo adicional observado, o perfil continua sob demanda nesta etapa.

### Evidência para a T42

O [ZIP do relatório PIT](../testing/t41-report-pit.zip) contém os sete arquivos da terceira medição, incluindo `index.html`, as páginas detalhadas, o CSS e `mutations.xml`. O ZIP de 26.354 bytes substitui a medição anterior no mesmo caminho estável em `docs/testing/`.

SHA-256 do ZIP: `e85c1774366c4865f8296218c8dc980334e3da242c8375c3059b7ffdc5e4e7dd`. Os sete arquivos e os links relativos foram conferidos contra a saída da terceira execução. O índice e a página do renderizador individual foram abertos em navegador a partir do ZIP extraído. Para consultar, extraia o ZIP e abra `index.html`.

### `clean verify` e revisão do diff

Os 17 testes dos renderizadores passaram na execução focada. Após os reforços, o `clean verify` retornou `BUILD SUCCESS`, com 116 testes executados, zero falhas, zero erros e zero ignorados no Surefire. A validação incluiu `RabbitTransportTest` (4), `MinioStorageTest` (8) e `ReportFlowTest` (18) com Docker Desktop 29.7.2 e Testcontainers 2.0.5. `ReportComposeIT` é uma suíte manual do Compose integrado e fica fora da descoberta padrão do Surefire.

O Maven registrou 33 min 42 s de tempo local, dos quais cerca de 28 min foram atribuídos a `Mass50ReportTest`. Na validação anterior, o build completo levou 6 min 06 s. A causa da diferença de tempo local não foi verificada. O tempo em relação ao limite de 15 min do job `verify` fica para a execução no GitHub Actions.

Enforcer validou JDK e Maven. Spotless verificou 51 arquivos Java e Checkstyle registrou zero violações. O JaCoCo carregou `target/jacoco.exec`, analisou 49 classes e gerou `target/site/jacoco/index.html` e `jacoco.xml`. O XML registrou 1.249 de 1.427 linhas e 400 de 609 ramos cobertos no projeto. O hash do ZIP PIT foi reconferido após o `clean verify`.

| Critério da issue | Conferência da entrega |
| --- | --- |
| PIT na montagem dos dados | Perfil `pit` no `pom.xml`, com três classes de teste e quatro classes mutadas, incluindo o tipo interno. As três execuções foram concluídas. |
| Resultado compreensível | A SPEC registra comandos, estado analisado, totais, os três mutantes detectados após a revisão e as cinco ocorrências restantes. |
| Relatório guardado para T42 | HTML e XML preservados no ZIP em `docs/testing/`. O caminho está pronto para compartilhamento pelo repositório quando a branch for integrada. |
| Qualidade preservada | `clean verify` e `git diff --check` passaram localmente. O diff abrange `pom.xml`, os três testes selecionados, esta SPEC e o ZIP. As configurações locais do IntelliJ foram preservadas. |
| Integração da entrega | A confirmação no GitHub Actions, a revisão por outro colaborador e a integração à `develop` ficam para a etapa do PR. |
