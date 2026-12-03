# ARGOS Report

Microsserviço de geração assíncrona de relatórios PDF do ARGOS.

Este bootstrap configura a base Maven e as verificações de qualidade.
A geração de PDFs e as integrações serão implementadas nas próximas tarefas.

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
O workflow, JaCoCo e o check obrigatório de CI pertencem à T40-report (#3).
