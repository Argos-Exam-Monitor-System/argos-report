# ARGOS Report

Microsserviço de geração assíncrona de relatórios PDF do ARGOS.

Este bootstrap configura a base Maven e as verificações de qualidade.
A geração de PDFs e as integrações serão implementadas nas próximas tarefas.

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
A fundação ainda não contém fontes Java ou testes de aplicação.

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
