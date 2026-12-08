# Massa sintética T48 para T39

Gerador versionado: `src/test/java/br/edu/argos/report/Mass50Fixture.java`.
Não altera os fixtures pequenos nem o código de produção. Reutiliza os DTOs
SessionReportData/ParticipantReportData, a sessão e o tipo de alerta do
fixture atual, ReportFixture para resolver/verificar imagens e os dois
modelos compilados no Maven.

## Gerar e conferir

Na raiz de argos-report, com JDK 21 e Maven Wrapper:

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=Mass50ReportTest"
.\scripts\Load-Mass50Evidence.ps1 -ValidateOnly
```

Se o Windows bloquear scripts pela política de execução, use um processo
temporário, sem alterar a política persistente da máquina:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Load-Mass50Evidence.ps1 -ValidateOnly
```

Para a carga, o mesmo comando aceita `-Alias mass50` no lugar de
`-ValidateOnly`, após configurar o alias de teste descrito abaixo.

Saídas em `target/fixtures/mass50/`:

| Arquivo | Conteúdo |
| --- | --- |
| session-report-data.json | Projeção geral T51 |
| individual/{participation_id}.json | 50 projeções individuais T51 |
| source-events.json | Fonte comum: sessão, participante, participação, conexão, sequência e TimelineEntry de cada evento |
| manifest.json | Versão, sessão, professor, participação representativa, 50 participation_ids, contagens, chaves, arquivos, hashes e vínculos dos 80 JPEGs |
| evidence/sessoes/{session_id}/{participation_id}/{evidence_id}.jpg | 80 JPEGs distintos, 480 × 270, gerados por padrão de pixels sintético |

São 50 participantes/participações encerradas, 100 computadores/conexões,
280 eventos (200 registros comuns e 80 alertas), 40 participações com dois
alertas cada e 10 sem alerta. Cada participação usa duas máquinas em momentos
distintos. Todos os alertas têm evidência received e objeto correspondente.
Os cinco estados de evidência já são cobertos pelos fixtures/testes menores.

Sessão `ec5bebb5-394b-30c3-ad01-2f4f3f2ff82a`, finalizada por deadline em
2026-12-04T15:00:00Z. Participação representativa (Sintético 001):
`f7a98de6-1eba-32da-b810-d7f144ef0d7d`.

UUIDs derivam de UUID.nameUUIDFromBytes com namespace `argos-t48-mass50-v1`.
Datas vêm da sessão de referência e deslocamentos fixos. O gerador não usa
relógio, Random ou fontes do sistema nas imagens. JSON é UTF-8/LF, datas
ISO-8601 UTC e mapas ordenados. O teste gera duas árvores e compara os
hashes dos 133 arquivos. Para JPEG byte a byte, preserve JDK/ImageIO e a
versão do gerador; ao mudar o codificador, regenere também o manifesto.
PDFs podem mudar de hash por metadados de criação, sem mudança de conteúdo.

PDFs e evidências de verificação:

- `target/reports/general-report-50.pdf`
- `target/reports/individual-report-50.pdf`
- `target/reports/mass50-results.txt`
- `target/reports/mass50-*.png`: páginas renderizadas para inspeção visual.

O teste procura os 50 nomes/matrículas no geral, exclui as outras 49
participações do individual e verifica cada JPEG efetivamente desenhado
no PDF. O marcador de oito bits identifica a captura, uma comparação de
pixels tolera a recodificação JPEG do exportador e a região de texto acima
da imagem deve conter os IDs de evidência/evento corretos (e participação
no geral). Não basta contar imagens ou verificar hashes do JSON.

## Carregar os JPEGs no MinIO de teste

Reutilize o provisionamento T08 do argos-infra (`minio/provision.sh`) e
suas políticas. O bucket argos-evidence deve existir. Configure um alias
do `mc` da T08 (RELEASE.2024-10-29T15-34-59Z) para um ambiente de teste
com a identidade de Evidências, que pode gravar `sessoes/*`. A identidade
de Relatórios só lê esses objetos; não a use para semear JPEGs. Não é
necessário ampliar políticas ou fornecer credencial root ao Report.

Com endpoint e credenciais de **teste** definidos externamente:

```powershell
mc alias set mass50 $env:MINIO_ENDPOINT $env:MINIO_EVIDENCIAS_ACCESS_KEY $env:MINIO_EVIDENCIAS_SECRET_KEY > $null
if ($LASTEXITCODE -ne 0) { throw 'Falha ao configurar alias MinIO de teste.' }
.\scripts\Load-Mass50Evidence.ps1 -Alias mass50
```

O script valida todos os hashes/caminhos antes de escrever, usa mc cp com
Content-Type=image/jpeg e as chaves exatas do manifesto. Não apaga objetos,
não altera buckets/políticas e não importa dados relacionais. Nova execução
grava nas mesmas chaves; em bucket versionado pode criar versões adicionais.
Um erro interrompe a carga, sem rollback de objetos já enviados. Não colocar
segredos em comandos literais, arquivos versionados ou logs.

O teste `MinioStorageTest.loadsMass50EvidenceAndProcessesBothT51Projections`
reutiliza o provisionamento Testcontainers T08 já existente: semeia os 80
objetos com identidade de teste separada e executa o processador com a
identidade restrita de Relatórios. T51 é o servidor local abaixo; MinIO é
real, RELEASE.2025-09-06T17-38-46Z. Os PDFs recuperados são salvos como
`target/reports/general-report-50-minio.pdf` e
`target/reports/individual-report-50-minio.pdf`.

```powershell
.\mvnw.cmd -B -ntp test "-Dtest=MinioStorageTest"
.\mvnw.cmd -B -ntp clean verify
```

## Servir o contrato T51 no teste local

Mass50FixtureServer é exclusivamente de teste, escuta em loopback e exige
X-API-Key. Lê o manifesto e os JSONs já gerados; reconhece somente a sessão
e as 50 participações da massa. Não grava banco nem representa a T51 real.

```powershell
.\mvnw.cmd -B -ntp test-compile dependency:build-classpath "-Dmdep.includeScope=test" "-Dmdep.outputFile=target/test-classpath.txt"
$fixtureClasspath = 'target/test-classes;target/classes;' + (Get-Content target/test-classpath.txt -Raw).Trim()
# Defina REPORT_FIXTURE_API_KEY externamente, com uma chave só de teste.
java -cp $fixtureClasspath br.edu.argos.report.Mass50FixtureServer target/fixtures/mass50 18090
```

Em outro terminal, use ReportDataClient com REPORT_API_BASE_URL=http://127.0.0.1:18090
e REPORT_API_KEY igual à chave do servidor. As rotas são:

```text
GET /api/v1/internal/sessions/{session_id}/report-data
GET /api/v1/internal/sessions/{session_id}/participations/{participation_id}/report-data
```

O teste local consulta todas as 51 rotas com ReportDataClient, exercitando
mapeamento e validação de contrato. Isso não habilita o consumidor na
aplicação. Copie a pasta gerada para fora de target se precisar preservá-la
antes de clean; os comandos de geração sempre recriam os artefatos.

## Pendências exatas para a T39 com API real

Consulta de argos-backend/develop no commit
`941d42140365b2d968ef041253c238f83be81100`: existe
[RelationalFixtures](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/941d42140365b2d968ef041253c238f83be81100/application/src/test/java/br/edu/argos/persistence/RelationalFixtures.java),
um auxiliar package-private com IDs aleatórios para testes JDBC; não há
importador de SessionReportData/ParticipantReportData nem comando de carga
da massa. As migrações criam o DER e carregam o catálogo blacklist, não esta
sessão. [InternalController](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/941d42140365b2d968ef041253c238f83be81100/application/src/main/java/br/edu/argos/contract/internal/InternalController.java)
ainda é exemplo estático. Portanto copiar JSONs para o backend ou servir
fixtures em outra porta não faz a API real consultar os 50 participantes.

Antes de reutilizar esta massa no teste de escala, falta:

1. Um carregador de teste no backend, adaptando RelationalFixtures para
   preservar os UUIDs do manifesto, ler source-events.json e produzir as
   mesmas projeções. Deve carregar usuarios, computadores, preset/itens,
   sessão finalizada, versão da blacklist, participacoes, conexoes, eventos
   e evidencias, mantendo FKs, sequência por conexão, horários e hashes.
   Precisa definir dados obrigatórios ausentes dos DTOs: identity_subject,
   identificador_hash da máquina, preset e versão assinada, hash do código
   de acesso, aceite, SO/conta e assinatura dos eventos. Os enums do DER
   diferem dos nomes HTTP; a conversão pertence ao backend. A carga deve
   ser transacional, repetível, limitada ao ambiente/namespace de teste e
   recusar colisões com dados alheios. Não foi inventado SQL de produção.
2. Vincular teacher_id do manifesto a um usuário professor autenticável no
   realm de teste e garantir propriedade da sessão (SessionOwnerLookup).
   Implementar/integrar as consultas T51 reais e autenticação X-API-Key;
   conferir que seus resultados equivalem aos JSONs após a carga.
3. Confirmar os 80 JPEGs no MinIO pelas chaves/hashes do manifesto e integrar
   a solicitação/estado de relatórios T27 com RabbitMQ e armazenamento.
   Preservam-se as pendências T48 de idempotência, concorrência e recuperação
   de failed não confirmado antes de ativar o consumidor real.
4. Na [T39, argos-infra #19](https://github.com/Argos-Exam-Monitor-System/argos-infra/issues/19),
   obter token do professor via argos-dashboard, Authorization Code + PKCE
   (sem Direct Access Grants), pedir por POST /api/v1/sessions/{id}/reports
   e consultar GET /api/v1/reports/{id} até conclusão. Usar session_id e
   participation_ids deste manifesto como entrada do k6, depois comparar
   1 e 3 instâncias e medir ponta a ponta/fila/Grafana. Esse trabalho não
   foi executado aqui; o servidor de fixtures não comprova LOAD-007/MQ-013.

Não foram alterados argos-backend, argos-infra, o Compose ou o índice Git.
