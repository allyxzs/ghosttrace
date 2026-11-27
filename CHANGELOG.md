# Changelog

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
