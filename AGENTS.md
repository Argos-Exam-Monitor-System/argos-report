# ARGOS Report

Este arquivo orienta o trabalho no repositório `argos-report`, o microsserviço de geração assíncrona de PDFs do ARGOS. A base é Java 21 e Maven, com Spring Boot 4.x e JasperReports 7 para a implementação do serviço. Confira no `pom.xml` e no código as versões e os componentes já presentes. Responda em português.

## Fontes do projeto

- Comece pela [issue do argos-report](https://github.com/Argos-Exam-Monitor-System/argos-report/issues). Confira escopo, dependências, critérios de pronto e comentários relevantes. Leia a spec da issue no caminho indicado na tarefa ou no repositório.
- A fonte de verdade dos contratos e das decisões é [argos-infra/docs/project](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project), que vale sobre qualquer documento deste repositório, issue ou cópia no Drive (`0312-Q15`). Leia de lá o [registro de decisões](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project/decisoes.md), os [contratos comuns](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project/contratos/README.md) e o [glossário](https://github.com/Argos-Exam-Monitor-System/argos-infra/tree/develop/docs/project/glossario.md), além do escopo, dos requisitos, da arquitetura e do plano de testes. A decisão `BCK-B5` e as decisões de relatórios estão no registro.
- Se a issue citar uma versão anterior de um documento, confira os IDs dos requisitos ou testes e os resultados esperados no `docs/project`. Em divergência que mude escopo, regra de negócio ou contrato, vale o `docs/project`: cite as fontes e registre a divergência em vez de contorná-la. Se uma fonte estiver indisponível, faça a análise possível com o material disponível e identifique o que depende da confirmação.
- Use o [POM do argos-backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/pom.xml) e o [Checkstyle do backend](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/config/checkstyle/checkstyle.xml) como referência para a base Java e as regras de qualidade.

## Fluxo de trabalho por issue

1. Trabalhe uma issue por vez. A spec registra objetivo, limites, dependências, contratos afetados, decisões confirmadas, pontos pendentes e como verificar cada critério de aceitação.
2. Antes de implementar, confira a branch e o `git status`. Leia o `README.md`, o `pom.xml` e o código relevante, quando existirem. Prepare em modo somente leitura um plano curto com os arquivos a alterar e as verificações a executar.
3. Após a validação da spec pelo responsável pela tarefa, implemente o escopo aprovado e preserve as alterações locais existentes. Reuse as convenções e o código do projeto. Se o escopo mudar, atualize a spec antes de seguir.
4. Compare o diff com a spec critério por critério. Registre os comandos executados, os resultados observados e o que ainda depende de revisão ou integração.

## Responsabilidades e contratos

- O PDF geral consolida sessão, participantes, alertas e evidências. O PDF individual apresenta a linha do tempo do participante. Confira os casos CT-086 e CT-087 na versão vigente do Plano de Testes.
- O serviço consome `api.relatorios.gerar` no RabbitMQ com `prefetch 1`. Os dados relacionais vêm exclusivamente das rotas internas do `argos-backend`, autenticadas por uma API key dedicada. Os prints vêm de `argos-evidence`. O PDF vai para o bucket `argos-relatorios`, na chave `relatorios/{sessao_id}/{relatorio_id}.pdf`.
- Publique o andamento em `api.relatorios.concluidos` com confirmação do broker. Use `processing` ao iniciar a geração, `ready` após gravar o PDF e `failed` na última das três tentativas, antes do envio à DLQ. Siga os campos e estados do [contrato de mensageria do argos-backend (`docs/contracts/messaging.md`)](https://github.com/Argos-Exam-Monitor-System/argos-backend/blob/develop/docs/contracts/messaging.md#apirelatoriosconcluidos).
- Preserve a idempotência da geração por relatório (`report_id` no contrato de mensageria) com múltiplas instâncias. Se o PDF já existir, republique `ready`. No consumo pelo backend, a chave de idempotência dos eventos é `report_id` mais `status`. A contagem das tentativas é do broker: as filas principais são quorum com `x-delivery-limit: 2`, e o consumidor lê o header `x-delivery-count` (ausente vale 0) para saber em que tentativa está, e que a última é a de valor 2 (`MQ-RT-18`). Antes do `nack`, espere 5 s na primeira falha e 15 s na segunda (`0412-espera`); na terceira o broker manda a mensagem para a DLQ. Nunca republique a mensagem em `api.relatorios.gerar` para atrasar a tentativa: quem espera é o consumidor, antes de devolver a mensagem. Na última tentativa, publique `failed` antes de a mensagem ir para a DLQ. Compile os modelos `.jrxml` no build, reduza os prints à largura da página e preserve as métricas de quantidade, falhas e tempo de geração.
- Mantenha credenciais, chaves e evidências reais fora do código, dos prompts e dos logs. Use dados sintéticos em testes e exemplos.

## Build e validação

- Use o Maven Wrapper na raiz do projeto quando estiver disponível. A verificação padrão é `./mvnw clean verify` no Linux ou macOS e `.\mvnw.cmd clean verify` no PowerShell. Confirme com a saída do build as verificações de Spotless, Checkstyle e JaCoCo que se aplicarem à issue.
- Para a T48, vincule as evidências aos casos do Plano de Testes e use Testcontainers para a integração com RabbitMQ e MinIO. Enquanto as rotas internas da T51 estiverem pendentes, comece o PDF geral com JSON de exemplo no formato previsto. Registre essa verificação como teste com dados de exemplo. A conclusão da T48 exige integração real com a API, RabbitMQ e MinIO no Compose.

## Git e revisão

- Siga o Git Flow da equipe. Crie branches no formato `tipo/descricao-curta` e use os prefixos `feat`, `fix`, `refactor`, `chore`, `docs` ou `test` nos commits.
- Integre a issue por PR para `develop`, com título no formato `[Tipo] Verbo no infinitivo + contexto`. Respeite a proteção de `main` e `develop` e a aprovação de outro colaborador.
- Faça commit, push, abertura de PR ou merge quando essas ações fizerem parte do pedido. Preserve o histórico compartilhado e o trabalho local existente.
