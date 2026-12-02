Analise a T03-report (argos-report #2) em modo somente leitura.
https://github.com/Argos-Exam-Monitor-System/argos-report/issues/2

Leia a spec t03-report-spec.md e o AGENTS.md, se existir. Confira o
estado da cópia local, o remoto origin, a branch atual, os refs remotos
e os arquivos já existentes, incluindo README.md, .gitignore e pom.xml.
O GitHub indicou que o repositório estava vazio. Reconfirme esse estado.

Use o develop de Argos-Exam-Monitor-System/argos-backend como referência.
Compare pom.xml, .gitignore, config/checkstyle/checkstyle.xml e
.mvn/wrapper/maven-wrapper.properties. Proponha como manter Java 21
e as mesmas regras de Spotless e Checkstyle em um projeto de módulo único.

Entregue um plano curto com os arquivos a criar ou alterar, a ordem do
bootstrap, as configurações de proteção no GitHub e as verificações de
cada critério. Inclua Maven verify, execução dos dois plugins, recusa de
push direto em main e develop e exigência de uma aprovação no PR.
O workflow e o check obrigatório de CI pertencem à T40-report (#3).

Encerre com o plano para revisão, mantendo arquivos, branches e
configurações do GitHub intactos.

## Aprovação e escopo de implementação — 2026-12-02

O responsável aprovou a implementação do plano nesta conversa, na branch
`chore/inicializar-argos-report`, encerrando antes de commit e push.
O texto original acima é preservado como histórico da análise somente leitura.

Implementar exclusivamente a fundação Maven de módulo único:
`br.edu.argos:argos-report:0.0.1-SNAPSHOT`, packaging `jar`, Java 21,
UTF-8 e parent Spring Boot 4.1.2. Sem fontes de aplicação ou integrações.
Workflow, JaCoCo e check obrigatório de CI ficam para T40-report (#3).

Criar pom.xml, README.md, .gitignore, config/checkstyle/checkstyle.xml,
mvnw, mvnw.cmd e .mvn/wrapper/maven-wrapper.properties.
Reutilizar Checkstyle e Wrapper de argos-backend/develop, Maven 3.9.11,
Wrapper 3.3.4 (only-script). Manter mvnw com LF e registrar modo 100755
no índice apenas na futura preparação do commit.

Ativar em build/plugins, na fase validate: Enforcer 3.5.0 (Java [21,22),
Maven [3.9,4)); Spotless 2.46.1 (Google Java Format 1.25.2 e
removeUnusedImports); Checkstyle plugin 3.6.0/engine 10.21.4, com as
mesmas regras do backend e verificação das fontes de teste.

Estado inicial: branch correta; spec AM (índice vazio e cópia de trabalho
preenchida), AGENTS.md e .idea/ não rastreados. Preservar essas alterações
e o índice. HEAD 89f73f2 tem árvore vazia; main e develop remotas existem.
Os dois commits adicionais da develop local não fazem parte deste bootstrap.

Validar javac, versão do Wrapper e clean verify; em cópia descartável,
executar spotless:check e checkstyle:check separadamente contra uma fonte
temporária inválida. Revisar também os arquivos novos fora do diff.
Resultados e pendências serão registrados abaixo após a execução.

## Resultados da implementação — 2026-12-02

Fundação criada conforme aprovado. Adicionado também `.gitattributes`
com `mvnw text eol=lf`: ajuste necessário para preservar LF nos checkouts,
pois o Git local está com core.autocrlf=true. O script atual tem zero CR.
README documenta pré-requisitos, validações, fluxo de PR e modo executável.

Referências consultadas em argos-backend/develop (hashes dos blobs):

- pom.xml: 223cdd07fec69290143cf719d2e322901940ea0c (adaptado para módulo único).
- .gitignore: 5ee10c866e293b4d0fa1c00e6a9dc9ef68d284ce.
- config/checkstyle/checkstyle.xml: ff7f11a74d6c5031d3746cdf9037551d19624654.
- .mvn/wrapper/maven-wrapper.properties: c0bcafe984fe33005eacbcfabe8b188e0f75afcd.
- mvnw: bd8896bf2217b46faa0291585e01ac1a3441a958.
- mvnw.cmd: 92450f93273470af42eeee491874afb2039b700a.

`git hash-object` confirmou igualdade dos cinco arquivos reutilizados.

### Comandos e evidências

- `git branch --show-current`: chore/inicializar-argos-report.
- `javac -version`: javac 21.0.12.
- `.\mvnw.cmd -version`: Apache Maven 3.9.11, Java 21.0.12 Oracle.
- `.\mvnw.cmd clean verify`: exit 0, BUILD SUCCESS.
- `.\mvnw.cmd -B -ntp clean verify`: repetição compacta após ajuste final
  da indentação do POM, exit 0, BUILD SUCCESS em 4.847 s.
- Log confirmou spotless:2.46.1:check (format-check),
  checkstyle:3.6.0:check (style-check), zero violações, e
  enforcer:3.5.0:enforce (build-toolchain), com RequireJavaVersion e
  RequireMavenVersion aprovados. Todos vinculados a validate.
- Sem fontes e testes nesta fundação; o aviso de JAR vazio é esperado.
- A primeira tentativa do Wrapper dentro do sandbox falhou ao consultar
  Target[0] do diretório .m2. A execução autorizada fora do sandbox passou,
  sem alterar o script de referência; cache e downloads Maven disponíveis.

Teste negativo em diretório temporário exclusivo `argos-report-t03-126d15b435024cd5b07a6f68fa2eb726`,
fora do repositório, contendo cópias do POM, Wrapper e configuração.
Fonte sintética `src/main/java/br/edu/argos/report/StyleProbe.java`:

```java
package br.edu.argos.report;
import java.util.*;
public class StyleProbe{public void run(){if(true) System.out.println("probe");}}
```

Na raiz dessa cópia, com execução autorizada fora do sandbox:

```powershell
.\mvnw.cmd -B -ntp spotless:check
$spotlessExit = $LASTEXITCODE
.\mvnw.cmd -B -ntp checkstyle:check
$checkstyleExit = $LASTEXITCODE
```

Spotless: exit 1, BUILD FAILURE por format violations em StyleProbe.java,
com diff da formatação esperada. Checkstyle: exit 1, BUILD FAILURE com
duas violações do engine 10.21.4: AvoidStarImport (2:17) e NeedBraces (3:43).
Cada objetivo foi executado separadamente; nenhuma fonte foi adicionada ao projeto.
A cópia descartável foi removida após a validação (incluindo fonte e artefatos);
os comandos, a fonte e os resultados necessários à reprodução estão acima.

### Proteções e revisão

Ruleset ativo consultado via API, sem alterações:
https://github.com/Argos-Exam-Monitor-System/argos-report/rules/28536415

Aplica-se a refs/heads/main e refs/heads/develop; exige pull_request com
required_approving_review_count=1, bloqueia non_fast_forward e deletion,
sem bypass_actors (current_user_can_bypass=never). Assim, aprovação obrigatória
e bloqueio de force-push estão conferidos pela configuração remota.
A recusa de push direto nas duas branches é evidência já testada pelo
responsável e informada nesta conversa; não houve nova tentativa de push.

Revisão: git diff --check sem erros; git diff e git diff --cached inspecionados;
arquivos novos lidos diretamente, pois ainda não constam no diff normal.
O índice continua contendo apenas a adição vazia preexistente da spec.
AGENTS.md e os arquivos .idea/ foram preservados; .idea/ agora é ignorada.
Arquivos de target/ são ignorados. Não houve stage, commit, push ou PR.

### Pendências para revisão e preparação posterior

- Revisar os arquivos locais e adicionar explicitamente o conteúdo atualizado
  da spec ao índice; não usar a versão vazia previamente staged.
- Na preparação do commit, após git add mvnw, executar
  `git update-index --chmod=+x mvnw` e conferir `git ls-files --stage mvnw`
  com modo 100755. O índice foi preservado nesta entrega.
- Revisão de outro colaborador e integração futura por PR para develop.
- T40-report (#3): workflow, JaCoCo e check obrigatório nas proteções.
- Execução nativa Linux/macOS não realizada neste ambiente Windows.
