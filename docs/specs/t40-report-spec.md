# T40-report · CI do Serviço de Relatórios

**Issue** [argos-report #3](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/3)  
**Status** Implementação e validação local concluídas; integração e proteções pendentes

## Objetivo e dependência

Executar o build, os testes e as verificações de qualidade do `argos-report` no GitHub Actions. Exigir o resultado do CI para integrar PRs em `main` e `develop`.

A issue depende da T03-report. Na consulta ao GitHub, o [PR #6](https://github.com/Argos-Exam-Monitor-System/argos-report/pull/6) estava aberto de `chore/inicializar-argos-report` para `develop`. O Maven Wrapper e o POM com Spotless e Checkstyle já estão na branch da T03. O `../../pom.xml` ainda não está disponível em `develop`.

## Escopo proposto

- Criar `../../.github/workflows/ci.yml` com runner Linux, JDK 21 e um job de nome estável para rodar `./mvnw -B clean verify`. Usar o [CI do backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/.github/workflows/ci.yml) como referência. Rodar nos PRs que tenham `main` ou `develop` como base. A proposta também roda em pushes nessas duas branches para verificar o estado integrado. O check obrigatório deve cobrir PRs de documentação também.
- Reaproveitar Spotless e Checkstyle já ligados ao ciclo Maven no [POM da T03](https://github.com/Argos-Exam-Monitor-System/argos-report/blob/chore/inicializar-argos-report/pom.xml). Configurar JaCoCo com `prepare-agent` antes dos testes e `report` em `verify`. Selecionar uma versão estável compatível com Java 21 e registrar a decisão. O limite de cobertura, o PIT e as funcionalidades do serviço ficam fora deste escopo.
- Preservar a revisão obrigatória e as demais regras em `main` e `develop`. Acrescentar nessas regras o check real produzido pelo job do GitHub Actions depois de validar sua execução no repositório. [Regras de proteção](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/available-rules-for-rulesets#require-status-checks-to-pass-before-merging)

## Ordem de integração proposta

1. Preparar `chore/configurar-ci-report` localmente a partir da branch remota do PR #6, preservando o trabalho local e mantendo os commits da T40 separados. Enquanto a T03 estiver em revisão, validar o build local e preparar o workflow.
2. O responsável confirmou que a branch atual já parte da T03 e orientou o revisor a integrar primeiro o #6 e depois o PR desta branch. O PR da T40 pode ser preparado enquanto a T03 aguarda revisão. Após a integração do #6, atualizar a base da T40 para `origin/develop`. Se o #6 entrar com squash ou rebase, reaplicar somente os commits da T40 sobre a nova base. Conferir que o diff final do PR contém apenas a T40 e aguardar o check verde e a revisão de outra pessoa.
3. Depois de validar o check no PR e integrar o workflow, acrescentar o check real à proteção de `develop`. Confirmar que o workflow também roda em um PR para `main`, como o de promoção da base, e exigir o mesmo check em `main`. Assim o PR #6 segue pelo fluxo atual enquanto o CI é preparado.

## Aceitação e evidências

| Critério | Como verificar |
| --- | --- |
| Pipeline verde | Abrir o PR da T40, conferir Java 21 e `./mvnw -B clean verify` no log do Actions, incluindo Spotless, Checkstyle e a execução do JaCoCo. Registrar o link da execução. |
| JaCoCo gera relatório quando há testes | Se a base ainda estiver sem fontes e testes, registrar a ausência de dados de cobertura na execução normal. Em cópia descartável, rodar `clean verify` com uma classe e um teste reais temporários e confirmar que o relatório contém dados de cobertura. |
| Checkstyle barra o merge | Após a integração do workflow e a configuração do check, abrir um PR descartável para `develop` com uma violação como ausência de chaves, mantendo a formatação aceita pelo Spotless. Conferir no log que a falha vem do Checkstyle e na interface do PR que o check obrigatório falhou e impede o merge. Encerrar esse PR sem integrar a violação. |
| Check exigido nas duas branches | Conferir os alvos `main` e `develop`, o nome real do check e a origem GitHub Actions nas regras. Registrar a evidência do check exibido como obrigatório nos PRs para as duas branches. |
| PR aprovado e integrado | Registrar o PR revisado por outro colaborador e o merge em `develop`. |

## Pontos para confirmar na leitura

- Versão do JaCoCo e nome do job, considerando as convenções atuais do repositório e o CI do backend.
- Disponibilidade da base Maven e do workflow em `main` e `develop` no momento da integração. A configuração das regras depende de acesso para editar a proteção no GitHub.

## Decisões aprovadas — 2026-12-03

O responsável aprovou o plano e confirmou a ordem de integração: PR #6
(T03) antes do PR de `chore/configurar-ci-report` (T40).

- Workflow `CI`, job com ID e nome `verify`, Ubuntu, Temurin 21 e timeout
  de 15 minutos; checkout v7 e setup-java v6, conforme CI do backend.
- PRs com base `main` ou `develop` e pushes nessas branches, sem filtros
  de caminhos; comando único `./mvnw -B clean verify`.
- JaCoCo 0.8.16, release estável de 24/10/2026 compatível com Java 21:
  https://www.jacoco.org/jacoco/trunk/doc/changes.html.
  `prepare-agent` em `initialize` e `report` em `verify`, HTML e XML.
- Spotless e Checkstyle permanecem em `validate`; sem duplicar passos no CI.
- Sem limite de cobertura, PIT, fontes de aplicação ou testes permanentes
  adicionados para simular cobertura. A prova usa uma cópia descartável.
- Alterações: workflow, POM, README e esta spec. Preservar `../../AGENTS.md`
  não rastreado e a spec histórica da T03.

## Evidências locais — 2026-12-03

- Branch `chore/configurar-ci-report`, HEAD `046c79284b00f66794e515a3d7a5adbe3f9ea698`,
  correspondente ao HEAD remoto do PR #6 consultado na análise.
- `javac -version`: 21.0.12. `.\mvnw.cmd -version`: Maven 3.9.11,
  Oracle Java 21.0.12, Windows 11.
- `.\mvnw.cmd -B clean verify`: exit 0, BUILD SUCCESS. Spotless
  `format-check`, Checkstyle `style-check` (zero violações), Enforcer
  `build-toolchain` (Java e Maven aprovados), JaCoCo `coverage-agent`
  e `coverage-report` executados. Surefire informou `No tests to run`;
  JaCoCo informou `Skipping JaCoCo execution due to missing execution data file`.
  Essa execução valida o ciclo Maven, mas não comprova cobertura.
- O Wrapper falhou inicialmente no sandbox com `NullArray` ao acessar o
  cache Maven, como na T03. A execução fora do sandbox passou, preservando
  os scripts do Wrapper.
- `git diff --check`: exit 0. Diff dos arquivos rastreados e conteúdo
  dos arquivos novos revisados; `mvnw` permanece com modo `100755`.

### Prova de cobertura em cópia descartável

Cópia exclusiva `argos-report-t40-162ff9d1c359445bb19ff43df9102494` no
diretório temporário do usuário, com POM, Wrapper e Checkstyle do projeto.
Apenas nessa cópia, adicionada dependência `org.junit.jupiter:junit-jupiter`
em escopo `test`, versão gerenciada pelo parent, e estas fontes sintéticas:

`src/main/java/br/edu/argos/report/CoverageProbe.java`:

```java
package br.edu.argos.report;

public class CoverageProbe {
  public int doubleValue(int value) {
    return value * 2;
  }
}
```

`src/test/java/br/edu/argos/report/CoverageProbeTest.java`:

```java
package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CoverageProbeTest {
  @Test
  void doublesValue() {
    assertEquals(42, new CoverageProbe().doubleValue(21));
  }
}
```

As primeiras execuções identificaram finais de linha nas fontes temporárias.
Após normalização via `.\mvnw.cmd -B -ntp spotless:apply clean verify`,
exit 0, BUILD SUCCESS, um teste executado sem falhas, erros ou skips.
Surefire 3.5.6 usou JUnitPlatformProvider. JaCoCo carregou os dados de
execução e analisou uma classe, preservando o `argLine` padrão do agente.

Inspeção dos artefatos:

- `target/jacoco.exec`: 28752 bytes.
- `target/site/jacoco/index.html`: 2873 bytes.
- `target/site/jacoco/jacoco.xml`: 1989 bytes, classe
  `br/edu/argos/report/CoverageProbe`, 7 instruções e 2 linhas cobertas,
  zero instruções ou linhas perdidas.

### Prova local de falha por Checkstyle

Na mesma cópia, adicionada `StyleProbe.java` no pacote da sonda:

```java
package br.edu.argos.report;

public class StyleProbe {
  public int positive(int value) {
    if (value > 0) return value;
    return 0;
  }
}
```

`.\mvnw.cmd -B -ntp spotless:apply verify`: Spotless normalizou e aprovou
as três fontes; Checkstyle falhou com exit 1, BUILD FAILURE, uma violação
`NeedBraces` em `StyleProbe.java:5:5`. A falha é especificamente do
`maven-checkstyle-plugin:3.6.0:check (style-check)`.
Isso comprova a falha local; o bloqueio de merge ainda exige prova no GitHub.

## Pendências de integração

- Commit, push e PR da T40; revisão de outro colaborador e integração
  depois do #6, conforme ordem confirmada pelo responsável.
- Após integração da T03, conferir a base remota e o diff exclusivo da T40,
  especialmente se o #6 entrar por squash ou rebase.
- Executar o workflow no Actions e registrar URL, SHA e nome real do check.
  A execução Linux ainda não foi realizada localmente.
- Reconsultar as proteções vigentes e exigir o check real do GitHub Actions
  em `develop` e `main`, preservando revisão e demais restrições.
- PR descartável com `NeedBraces` deve falhar especificamente no Checkstyle
  e mostrar bloqueio de merge; encerrá-lo sem integrar. Conferir também
  o check obrigatório em PR para `main` e em PR somente de documentação.
- Para `main`, garantir base Maven e workflow no PR de promoção antes de
  exigir o check. Conferir execuções de push após integração nas duas branches.
- Planejamento e documentos vigentes de requisitos, C4 e testes não foram
  disponibilizados nesta análise; confrontar eventuais exigências adicionais.

Nenhuma fonte, teste ou dependência JUnit da sonda foi adicionada ao projeto.
A cópia descartável foi removida após a inspeção dos artefatos e o teste negativo.
Não houve stage, commit, push, PR, merge ou alteração de proteção nesta etapa.
