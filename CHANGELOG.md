# Changelog

## 0.2.0 — 2026-12-14

Primeira versão que compila e roda de verdade: a 0.1.x nunca tinha sido compilada
(`STATUS.md` registrava isso) e tinha dois erros de compilação — `incidentId` como `Long`
para um id `UUID` e `EmbeddedKafkaBroker` abstrato instanciado no teste. Super update com
correções reproduzidas, dashboard e endpoints novos. Spring Boot 3.5.0 → 3.5.16,
OpenTelemetry 2.12.0 → 2.20.1.

### Corrigido
- **Compilação**: `PatternDetectionService`/`IngestionResult` agora usam `UUID`; teste de
  Kafka embutido usa `EmbeddedKafkaKraftBroker`.
- **Deduplicação nunca casava**: `occurredAt` com nanossegundos não igualava o
  `timestamptz` gravado (precisão de microssegundos) — a normalização trunca para µs.
- **Ingestão duplicava em retry**: reenvio do mesmo evento agora é idempotente
  (`duplicate: true`), e falha de detecção após gravar não vira mais 500.
- **Detecção**: janela ancorada no evento (não no relógio do servidor), contagem histórica
  que não encolhe, `firstSeenAt` é a ocorrência mais antiga, incidente `RESOLVED` reabre,
  produtores diretos ao Kafka também detectam, `FATAL` conta como erro na correlação e a
  configuração é validada na subida (`min-occurrences >= 2`, `window-minutes >= 1`).
- **Sanitização**: trim + caixa padronizada de `eventType`/`severity` (`" error "` não
  disparava detecção e deduplicava diferente), caracteres de controle removidos (anti
  log-forging), status HTTP/duração impossíveis descartados, relógio adiantado ancorado,
  truncamento sem partir pares de substituição Unicode, atributos limitados (32 chaves,
  valores ≤ 512, JSON ≤ 16 KB) e sensíveis mascarados (`password`/`token`/`authorization`…).
- **API**: `PATCH status` sem corpo/campo era NPE 500 — agora 400; listas sem teto ganharam
  `limit` (≤ 500); timeline sem teto/N+1 virou consulta única com ≤ 500 passos e flag
  `truncated`; relatório escapava nada (injeção de Markdown via `|`/quebra de linha) e
  truncava a janela em segundos; replay embutia atributos como string duplamente codificada;
  handler global cobre 404/405/500 em JSON sem stacktrace.
- **Kafka/operacional**: produtor com `max.block.ms` de 5 s (broker fora do ar segurava a
  thread da API por até 60 s), consumidor com `max.poll.records` 100, `ProductionGuard`
  aborta na subida do contexto (não depois do servidor no ar) e confere o Kafka.
- **Docker/compose**: imagem multi-stage sem root com healthcheck (antes copiava um jar
  pré-compilado como root), compose sobe a aplicação, portas só em `127.0.0.1` e listeners
  do Kafka separados para host e rede interna (antes o app em container não alcançava o broker).

### Adicionado
- Dashboard embutido em `/` (identidade "espectro noturno", sem fontes externas): cards de
  stats, incidentes filtráveis, timeline em waterfall, relatório, ações de status/replay,
  simulação de falha e modo demonstração rotulado quando a API está fora do ar.
- `GET /api/v1/stats`, `GET /api/v1/events` (busca), `GET /api/v1/incidents/{id}/replays`,
  filtros `service`/`limit` em incidentes, `resolvedAt` (migration `V2` + índices).
- `LICENSE` MIT, `Makefile` (`make verify`), CI (build + testes + imagem Docker),
  `.dockerignore`.
- Testes: 23 → 37 (integração ponta a ponta da API sobre H2, regressões da 0.2.0,
  controller). Verificação real em `STATUS.md`.

### Quebra de compatibilidade
- Construtores de `IngestionService` e `CorrelationService` mudaram; `onNewError` recebe o
  instante do evento e devolve `UUID`; `IngestionResult` ganhou `duplicate`; `Timeline`
  ganhou `truncated`; removidos `AsyncConfig` (executor sem uso) e o pacote `messaging`
  vazio; `ReportGenerator` não depende mais do repositório de eventos.

## 0.1.1 — 2026-11-26

Auditoria corretiva pré-publicação. Sem dependências novas; stack preservada.

### Corrigido
- **Contrato Kafka coerente:** o produtor serializava `EventRequest` como String JSON (payload duplamente codificado) e o consumidor esperava objeto — agora produtor e consumidor usam o mesmo `ObjectMapper` (`JavaTimeModule`, datas ISO-8601, `FAIL_ON_UNKNOWN_PROPERTIES=false`), com `EventRequest` tipado em ambos os lados.
- **Processamento real no consumidor:** antes apenas logava o traceId; agora valida, deduplica (`traceId+service+eventType+occurredAt`), persiste apenas eventos inéditos (produtores diretos), correlaciona por `traceId` com log estruturado `event=correlated` e expõe o gancho `EventEnricher` para regras futuras.
- **Poison pills:** `ErrorHandlingDeserializer` neutraliza payloads ilegíveis; `DefaultErrorHandler` aplica 2 tentativas (backoff 1 s) e descarta com log de auditoria (topic/partition/offset/causa) — sem perda silenciosa (cópia durável no PostgreSQL como fonte de verdade).
- **Fingerprint consistente** entre API, Kafka e deduplicação via `EventSanitizer` compartilhado (antes, a lógica vivia duplicada na `IngestionService`).
- **Timestamps:** `occurredAt` recebia `Instant.now()` duas vezes em pontos diferentes; a normalização única no `EventSanitizer` fixa o instante no início do fluxo.

### Segurança
- Perfil `prod`: credenciais (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`) sem valor padrão — ausência aborta o startup; `ProductionGuard` rejeita a senha de desenvolvimento; Actuator restrito a `health` sem detalhes.
- Handler global agora cobre corpo ilegível, parâmetros inválidos e `IllegalArgumentException` (antes, erro 500 com stacktrace).

### Adicionado
- `EventSanitizer`, `EventPersistenceService`, `CorrelationService`, `EventEnricher` (gancho), `ProductionGuard`, perfil `prod`.
- Índice composto `idx_events_trace (trace_id, service_name, event_type, occurred_at)` para a deduplicação do consumidor.
- Testes: round-trip de serialização Kafka (mapper compartilhado + poison pill), round-trip contra broker embutido (`spring-kafka-test`), Kafka indisponível (fail-fast), consumidor (delegação, falha relançada, nulo), correlação (duplicado, inédito, inválido, enriquecedor quebrado), sanitização/fingerprint, e o de ingestão atualizado ao novo contrato.
- Documentos `ARCHITECTURE.md`, `STATUS.md`, `CHANGELOG.md`.

### Quebra de compatibilidade
- Construtores de `IngestionService` e `EventConsumer` mudaram (injeção de `EventPersistenceService` e `CorrelationService`); o consumidor agora recebe `EventRequest` tipado.

## 0.1.0 — 2026-11-26

- MVP inicial: API de ingestão, PostgreSQL (Flyway), Kafka, detecção de intermitência por fingerprint, timeline, replay registrado (sem execução), relatório Markdown, OpenTelemetry, docker-compose, Dockerfile, testes unitários iniciais.
