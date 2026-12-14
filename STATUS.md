# STATUS do GhostTrace — 2026-12-14 (0.2.0)

## Como executar os testes

`make verify` (ou `mvn -B verify`, Java 25, Maven 3.9+). Nenhum serviço externo necessário:
integração sobre H2 e round-trip Kafka com broker embutido (`spring-kafka-test`).

## Verificação real desta versão

Executado em 2026-12-14 com Temurin JDK 25.0.5.1 e Maven 3.9.16:

- `mvn test`: **36/36 testes verdes** (unitários + integração ponta a ponta da API sobre H2:
  ingestão idempotente, detecção, timeline, relatório com escape, replay com atributos
  mascarados, stats, busca e erros em JSON).
- `mvn package -DskipTests`: jar `ghosttrace-0.2.0.jar` (82 MB) gerado.
- Dashboard servido e fotografado em Chromium headless (modo demonstração, API fora do ar):
  cards, incidentes, timeline em waterfall, relatório e eventos conferidos visualmente.

### Não executado localmente (limites honestos)

- **`KafkaRoundTripEmbeddedTest`** (1 teste): o broker embutido não sobe no ambiente de
  desenvolvimento desta sessão (TCP local de processos Java é bloqueado pelo sandbox). O
  teste compila e roda na CI, onde há rede local normal. Total da suíte: 37 testes.
- **Docker**: imagem e compose não foram buildados localmente (sem Docker no ambiente);
  a CI builda a imagem. O compose completo (PostgreSQL + Kafka + app) não foi exercitado
  de ponta a ponta.
- **PostgreSQL real**: a integração usa H2 em modo PostgreSQL com schema do Hibernate;
  as migrations Flyway (`V1`/`V2`) não rodaram contra um PostgreSQL de verdade nesta sessão.
- **Perfil `prod`** não foi executado; o `ProductionGuard` é coberto por revisão de código.

## Implementado

- Ingestão idempotente com sanitização completa (caixa/trim/controle, máscara de segredos,
  limites de atributos, precisão de microssegundos para a deduplicação casar).
- Detecção de intermitência ancorada no evento, com reabertura de incidente resolvido,
  contagem histórica e cobertura de produtores diretos ao Kafka.
- Timeline limitada com flag de truncamento, relatório Markdown com escape, replay com
  atributos como objeto, busca de eventos, stats e dashboard embutido.
- Perfil `prod` com credenciais obrigatórias, `ProductionGuard` na subida do contexto,
  Actuator mínimo; erros da API em JSON sem stacktrace.
- Docker multi-stage sem root + healthcheck, compose com a aplicação e portas locais.

## Planejado / parcial (não declarar como concluído)

- Execução real do replay (hoje: cenário registrado, sem execução).
- Detecção estatística e correlação entre fingerprints distintos.
- Autenticação/autorização na API.
- Cache de traces recentes no consumidor.
