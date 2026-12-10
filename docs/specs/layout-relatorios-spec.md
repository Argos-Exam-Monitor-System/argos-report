# SPEC — Leiaute dos relatórios geral e individual

**Pedido:** refatorar a visualização dos relatórios no argos-report: leiaute, hierarquia das informações e formatação.  
**Status:** aprovada pelo responsável em 10/12/2026, com a opção A para os identificadores técnicos. Implementação na branch `refactor/layout-relatorios`.  
**Base:** `6a57a37`, `develop` e `origin/develop` do argos-report.

## Objetivo

Os PDFs atuais repetem informação e misturam o que o professor precisa ler com
referências de auditoria. A revisão reorganiza os dois relatórios para que quem
revisa a sessão encontre primeiro quem teve alerta, o que aconteceu, quando e a
captura. Os dados, os contratos e as validações dos renderizadores não mudam.

## Problemas encontrados nos PDFs de 6a57a37

- "UTC" aparece nos detalhes da sessão, nos cabeçalhos das colunas, em cada título de alerta e no rodapé. A data completa se repete em todo horário, mesmo em sessões de um dia.
- No geral, nome e matrícula aparecem na tabela e de novo no grupo de alertas, e o ID da participação se repete em cada alerta do mesmo participante.
- Cada alerta traz até três UUIDs e o tipo técnico (`process_started`) ao lado do rótulo traduzido. No individual, cada evento comum ocupa quatro linhas, metade técnicas (IDs, origem e recebimento).
- "Captura do alerta" precede toda imagem disponível.
- Faixas preenchidas em títulos, cabeçalhos de tabela e resumo competem entre si; o resumo do individual junta participante, horários, estado e contagem num bloco só.

## Decisões

1. **Identificadores técnicos em apêndice (opção A).** UUIDs de sessão, participação, participante, computador, conexão, evento e captura, o tipo técnico do evento, a origem e o horário de recebimento saem do corpo e vão para "Referências técnicas", em página própria no fim do PDF. Cada alerta (geral) e cada evento (individual) recebe um número de referência `#n`, que também abre a linha correspondente do apêndice. A rastreabilidade definida na revisão visual da T48 continua no PDF.
2. **Horários.** Continuam em UTC. A indicação aparece uma vez na abertura e no rodapé de cada página. Horários na data de início da sessão mostram só `HH:mm:ss`; os de outra data mostram `dd/MM/yyyy HH:mm:ss`.
3. **Abertura.** Tipo do relatório, título (sessão no geral, participante no individual), dados de contexto em uma grade e indicadores em blocos: participantes, participantes com alerta, alertas e capturas disponíveis no geral; alertas, eventos, computadores e capturas no individual.
4. **Corpo do geral.** Tabela de participantes sem preenchimento no cabeçalho e com a contagem de alertas destacada quando maior que zero. Alertas agrupados por participante, com o horário numa coluna à esquerda, o rótulo traduzido, o item associado, a análise e a captura. A legenda da captura só aparece quando ela falta ou chegou com atraso.
5. **Corpo do individual.** Tabela de computadores (nome, início e fim) e linha do tempo com o horário à esquerda. Alertas em negrito, com marca lateral e a etiqueta "ALERTA"; eventos comuns em peso regular. Os dados observados do evento continuam no corpo, traduzidos.
6. **Navegação.** Marcadores do PDF para as seções e, no geral, para cada participante com alerta. Rodapé com "Página n de m".
7. Paleta, fonte Outfit incorporada, marca e redução das capturas (R4) seguem a T48.
8. **Rótulos.** Os eventos gerados pela API no catálogo de `argos-infra/docs/project/contratos/eventos-e-integridade.md` (desconexão, saída voluntária, conexão simultânea, troca de computador, chave HMAC, reinício sem rede, cadeia quebrada e os dois de evidência) ganham rótulo em português; antes saíam como "Evento de monitoramento". Os dados observados mais comuns também ganham rótulo, `true`/`false` viram sim/não, e um `*connection_id` de uma conexão da participação aparece pelo nome do computador.

## Pendente

- **Fuso de exibição.** A dashboard mostra o horário local do navegador e o PDF mostra UTC. Não há decisão no `docs/project` sobre o fuso dos relatórios; a troca para um fuso local depende de decisão da equipe e fica fora desta revisão.
- ~~Alerta do servidor sem captura~~: resolvido; alertas com `origin = server` e sem evidência mostram "Detectado pelo servidor, sem captura".

## Limites

- Sem mudança de contrato, de mensageria, de armazenamento ou dos dados consultados.
- As validações de consistência dos renderizadores ficam como estão.
- O CT-086 e o CT-087 deixam o leiaute "a definir"; esta revisão é a proposta de leiaute para eles.

## Verificação

- Testes dos renderizadores e da massa de 50 atualizados para o novo texto, com a associação imagem → `#n` → IDs do apêndice no lugar da busca de IDs acima da imagem.
- `.\mvnw.cmd -B -ntp clean verify` com Spotless, Checkstyle e JaCoCo.
- Inspeção visual das páginas renderizadas pelo PDFBox: exemplo sintético, massa de 50 e estados vazios.

## Registro de implementação e validação

### Arquivos

- `report-styles.jrtx`, `general-report.jrxml` e `individual-report.jrxml`: novo leiaute, apêndice em página própria (grupo `Part` com `startNewPage`), marcadores com `bookmarkLevelExpression`, links `#n` com `LocalAnchor` e "Página n de m" com `evaluationTime="Auto"`.
- `ReportFormatting`: abertura comum (`Header`), horários relativos à data da sessão, notas de captura e rótulos. `GeneralReportRenderer` e `IndividualReportRenderer`: novas linhas do corpo e do apêndice; as validações de consistência não mudaram.
- Testes: `GeneralReportRendererTest`, `IndividualReportRendererTest` e `Mass50ReportTest` atualizados, e `PdfReading` (leitura de corpo, apêndice, referências e marcadores). Novos cenários: data só fora do dia da sessão, notas de captura atrasada, pendente, inconsistente e não recebida, ausência de UUID e de tipo técnico no corpo, marcadores e links.

### Comandos e resultados — 10/12/2026

- `.\mvnw.cmd -B -ntp test "-Dtest=GeneralReportRendererTest,IndividualReportRendererTest,Mass50ReportTest,EvidenceImageTest"`: 25 testes, sem falhas.
- `.\mvnw.cmd -B -ntp clean verify`: código `0` em 5 min 13 s. Surefire com 118 testes, sem falhas, erros ou ignorados; Spotless com 52 arquivos limpos; Checkstyle com zero violações; JaCoCo analisou 50 classes; os dois `.jrxml` compilaram no build. Executado numa cópia da árvore de trabalho sem `target/` e sem `.env`, porque o JAR em `target/` estava em uso pelo Report local na porta 8083, que não foi parado.
- Depois de `3b9829d` (alerta do servidor sem captura), `.\mvnw.cmd -B -ntp clean verify`: código `0` em 4 min 46 s. Surefire com 119 testes, sem falhas, erros ou ignorados; Spotless com 52 arquivos limpos; Checkstyle com zero violações; JaCoCo analisou 50 classes. Mesma cópia da árvore de trabalho, pelo mesmo motivo.
- PIT (T41) não foi reexecutado.

### Fluxo integrado — 10/12/2026

A stack local (`iniciar.sh`: infra no Docker, backend em 8080, Report em 8083 com o JAR desta branch e dashboard em 5173) recebeu uma sessão sintética encerrada, gravada direto no Postgres e no MinIO: 10 participantes, 12 alertas com itens diferentes do preset do sistema "Prova sem IA e sem comunicação" (sites, programas e extensões), 10 capturas JPEG com SHA-256 conferido, uma captura recebida com atraso, uma não recebida e um alerta do servidor (`participant_disconnected`). Os alertas não passaram pelo cliente.

Pela dashboard, o professor pediu o geral e o individual de uma participação. Os dois chegaram a `pronto` (geral com 7 páginas, individual com 3), sem WARN nem ERROR no log do Report. Os PDFs baixados do bucket `argos-relatorios` têm o SHA-256 registrado em `relatorios`. A inspeção das páginas conferiu indicadores, tabela, itens associados, capturas vindas do MinIO, análise do professor, notas de captura, "Detectado pelo servidor, sem captura" e o apêndice com #1 a #12. A sessão sintética, os registros ligados a ela e os objetos no MinIO foram apagados depois do teste.

### Inspeção visual

PDFBox renderizou a 90 e a 110 dpi o geral e o individual sintéticos, o geral vazio, a massa de 50 (geral com 47 páginas, das quais as 4 últimas são o apêndice; individual com 3) e uma sessão sintética de demonstração com seis participantes e os estados de captura. Foram conferidos a abertura, a continuação da tabela, a repetição do participante, as transições com captura, a troca de computador, o apêndice e os estados vazios, em tela e sem impressão física. O geral da massa de 50 passou de 42 para 47 páginas por causa do apêndice em página própria.

### Limitações

- No fluxo integrado, a massa foi gravada direto no banco: a detecção dos itens da blacklist pelo cliente e a classificação pela API não foram exercidas.
- O fuso de exibição continua pendente de decisão da equipe.
