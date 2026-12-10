# ADR 0001 — Serviço de Relatórios separado

- **Status** proposta de registro da decisão existente. Revisão do Nathan pendente.
- **Data do registro** 2026-12-08.
- **Escopo** T43-report e operação do Serviço de Relatórios.
- **Issue** [argos-report #5](https://github.com/Argos-Exam-Monitor-System/argos-report/issues/5)

## Contexto

O ARGOS gera PDFs gerais da sessão e individuais por participação (RF-45 e RF-46). A geração deve preservar a disponibilidade das operações interativas (RNF-16). O RNF-35 requer um componente independente dos serviços centrais, capaz de tratar pedidos em várias instâncias, coordenar a geração por relatório e encaminhar falhas repetidas para tratamento separado. O RNF-36 pede medir os efeitos da escala. [Requisitos do projeto](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/requisitos/requisitos.md)

O ADR 0001 do backend deixou em aberto a evolução para um módulo interno ou serviço independente depois da fundação do monólito. A decisão `PL-D1` registra o Serviço de Relatórios como o microsserviço de geração assíncrona em Spring Boot e JasperReports. [ADR 0001 do backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/adr/0001-modular-monolith.md)

## Alternativas examinadas

| Alternativa | Consequências para o ARGOS |
| --- | --- |
| Worker assíncrono como módulo no processo da API | Um artefato e uma implantação simplificariam a operação. A execução concorreria pelos recursos do processo da API e a capacidade de renderização acompanharia a escala e o ciclo de vida daquele processo. |
| Worker assíncrono em serviço próprio | Permite operar e escalar a renderização separadamente. Acrescenta implantação, comunicação entre serviços e coordenação de falhas e reentregas. É a arquitetura registrada em `PL-D1`. |

A comparação descreve os efeitos das alternativas para este serviço. A fonte histórica da escolha é o [registro de decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md).

## Decisão e responsabilidades

O `argos-report` consome `api.relatorios.gerar` no RabbitMQ, consulta os dados pela API interna, lê evidências no MinIO, renderiza os PDFs com JasperReports e publica o andamento em `api.relatorios.concluidos`. O estado público do pedido e a autorização de acesso para professor e coordenador são responsabilidades do backend. A Infra fornece a topologia do broker, os buckets e as credenciais dedicadas.

O isolamento permite que a API continue atendendo à sessão enquanto pedidos aguardam na fila e que o worker seja dimensionado conforme a demanda de geração. A decisão `BCK-B5` mantém o acesso aos dados do domínio na API interna, sem conexão do serviço com o PostgreSQL. `0612-chaves-internas` distingue a chave da T51, usada para dados, da chave usada para reservar e finalizar a geração. O C4 ainda representa leitura direta do banco. A página de arquitetura registra essa divergência e aponta para `BCK-B5`. [Decisões `PL-D1`, `BCK-B5` e `0612-chaves-internas`](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md) · [Arquitetura](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/arquitetura/README.md)

## Consequências e riscos

- O andamento passa a depender de RabbitMQ, API interna e MinIO. Confirmações do broker, ack manual e fila de mensagens mortas dão suporte ao tratamento de falhas. Circuitos e métricas ajudam a observar indisponibilidade e tempo de geração.
- A concorrência e as reentregas exigem coordenação por `report_id`. A API autoriza a reserva e a finalização. O worker usa uma versão temporária, grava o definitivo de forma condicional e reaproveita o recibo quando a conclusão já está autorizada. [Decisões `0612-reservas` e `0612-bucket-temporario`](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/decisoes.md)
- A operação exige provisionamento, credenciais externas, monitoramento da fila e tratamento de falhas. A recuperação de `failed` sem confirmação e a limpeza de versões temporárias permanecem pendentes.
- A SPEC da T48 registra a recuperação do backlog após parada do worker (RPT-009), a disputa pelo PDF definitivo (CA-03) e a distribuição de pedidos (MQ-013). O ganho de desempenho entre uma e três instâncias fica para a medição da T39 (LOAD-007). [Evidências da T48](../specs/t48-report-spec.md#evidências-do-jar-e-do-rpt-009) · [Plano de testes](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/testes/plano-de-testes.md)

## Referências e revisão

- [SPEC da T43](../specs/t43-report-spec.md) e [SPEC da T48](../specs/t48-report-spec.md).
- [Contratos do projeto](https://github.com/Argos-Exam-Monitor-System/argos-infra/blob/develop/docs/project/contratos/README.md) e [contrato da reserva](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/specs/reserva-geracao-relatorio.md).
- Parecer do Nathan e registro da revisão no PR pendentes.
