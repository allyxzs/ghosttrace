# Arquitetura do GhostTrace

## Visão geral

O GhostTrace é um serviço Spring Boot (Java 25, Spring Boot 3.5.16) que ingere eventos de aplicações Java com contexto OpenTelemetry, os persiste no PostgreSQL, os publica no Kafka e os processa de forma assíncrona para correlação por `traceId`, deduplicação e detecção de intermitência. O dashboard web é servido pela própria aplicação em `/` (`src/main/resources/static/index.html`, sem fontes externas; modo demonstração rotulado quando a API está fora do ar).

## Componentes

### API de ingestão (síncrono)

`POST /api/v1/events` → `IngestionController` → `IngestionService`:

1. Normaliza o payload (`EventSanitizer`: truncamentos, defaults, `Instant`).
2. Valida obrigatórios (`traceId`, `serviceName`).
3. Calcula o fingerprint SHA-256 de `serviceName|operation|exceptionType` (32 hex).
4. Persiste a cópia durável no PostgreSQL via `EventPersistenceService` (mesmo mapeamento do consumidor).
5. Publica o objeto normalizado no Kafka (tópico `ghosttrace.events`, chave = fingerprint).
6. Se a severidade é ERROR/FATAL, aciona `PatternDetectionService.onNewError(fingerprint)`.

### Kafka

Contrato: valor = objeto `EventRequest` serializado como JSON plano (nunca String JSON duplamente codificada); timestamps ISO-8601 (`JavaTimeModule`); `FAIL_ON_UNKNOWN_PROPERTIES=false` para evolução do contrato; chave = fingerprint; produtor idempotente com `acks=all`.

Consumo: `EventConsumer` → `CorrelationService`. Proteções: `ErrorHandlingDeserializer` (payload ilegível → registro nulo, sem travar o poll) e `DefaultErrorHandler` (2 tentativas com backoff de 1 s; depois, descarte auditado com topic/partition/offset/causa).

Recuperação: a cópia durável no PostgreSQL (gravada antes da publicação) é a fonte de verdade. Falha de publicação ou de processamento não resulta em perda de dados de investigação; o tópico usa `auto.offset.reset=earliest` para grupos novos, e o descarte audita o que saiu.

### Processamento assíncrono (consumidor)

`CorrelationService.process`:

1. Normaliza e valida (sem obrigatórios → rejeição em log, sem persistir).
2. Deduplicação: `existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt` — eventos já gravados pela API (ou reentregas) não são persistidos novamente; a persistência só ocorre para eventos inéditos de produtores diretos ao Kafka.
3. Correlação: carrega o trace completo por `traceId`, conta serviços e erros do trace e registra em log estruturado `event=correlated`.
4. Enriquecimento: `EventEnricher` (SPI interno, nenhum registrado por padrão); falha em um enriquecedor é isolada.

### Persistência

PostgreSQL 17. Flyway (`V1__initial_schema.sql`, `V2__resolved_at_and_indexes.sql`): tabelas `events` (índices por `trace_id` composto — também atende a verificação de duplicidade — `fingerprint` e `occurred_at`), `incidents` (fingerprint único, protege contra corridas de criação; corrida residual tratada em código) e `replays`. Mapeamento JSONB via `@JdbcTypeCode(SqlTypes.JSON)` (Hibernate 6). JPA `ddl-auto: none` — o schema é da Flyway.

### Detecção de intermitência

Heurística configurável: ≥ `ghosttrace.detection.min-occurrences` (padrão 2, mínimo 2) ocorrências do mesmo fingerprint dentro de `ghosttrace.detection.window-minutes` (padrão 30) abre/atualiza um `Incident` (status OPEN/INVESTIGATING/RESOLVED). A janela é ancorada no instante do evento, a contagem é o total histórico do fingerprint, incidente RESOLVED reabre se a falha voltar e produtores diretos ao Kafka também disparam a detecção. É uma heurística explícita — ainda não há modelos estatísticos, e as regras de correlação entre fingerprints distintos não estão implementadas.

### Timeline, replay e relatório

`GET /incidents/{id}/timeline` (`TimelineBuilder`) reconstrói a sequência por trace em consulta única, limitada a 500 passos com flag `truncated`. `POST /incidents/{id}/replay` (`ReplayService`) registra o cenário JSON; a execução controlada de chamadas reais não está implementada. `GET /incidents/{id}/report` (`ReportGenerator`) gera Markdown.

## Segurança

Perfil `prod` (`application-prod.yml`): `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` e `KAFKA_BOOTSTRAP_SERVERS` sem valor padrão (ausência aborta o startup); `ProductionGuard` rejeita a senha de desenvolvimento; Actuator expõe apenas `health` sem detalhes. Validação de entrada em duas camadas (Bean Validation + `IngestionService.validate`) e handler global de erros sem stacktrace no corpo da resposta. `ProductionGuard` cobre a senha do banco; as demais variáveis obrigatórias são exigidas pelo YAML do perfil prod, e nenhum dado sensível do payload vai para os logs (o consumidor loga contadores, não conteúdo).

## Limitações conhecidas

- `IngestionService.ingest` não é transacional: persistência e publicação são etapas independentes (falha de publicação não desfaz a persistência, por design — a cópia durável é a fonte de verdade).
- A detecção é por fingerprint; padrões que cruzam fingerprints (mesma causa raiz com operações diferentes) não são agregados.
- Replay registra o cenário; não executa chamadas reais.
- Não há autenticação/autorização na API — pressupõe rede protegida; a exposição pública exigirá um gateway com auth.
- `CorrelationService` consulta o banco por mensagem; um cache de traces recentes reduziria a carga.
- Enriquecimento é um gancho; nenhuma regra concreta registrada por padrão.
