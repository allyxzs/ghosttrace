# GhostTrace

GhostTrace é uma plataforma de investigação de falhas intermitentes em aplicações Java. Ela captura eventos com contexto OpenTelemetry, os persiste no PostgreSQL, publica no Kafka e reconstrói a linha do tempo de uma operação para que incidentes que “somem” possam ser analisados depois.

> Estado: MVP funcional de ingestão, processamento assíncrono, detecção heurística e relatórios. Veja `STATUS.md` para o que está implementado e o que é planejado.

## Arquitetura

Detalhes em `ARCHITECTURE.md`; histórico em `CHANGELOG.md`. Resumo:

```
Aplicação instrumentada (OTel) ──▶ POST /api/v1/events
                                        │
                                        ├─▶ PostgreSQL (cópia durável, fonte de verdade)
                                        └─▶ Kafka (topic: ghosttrace.events, key: fingerprint)
                                                  │
                                                  ▼
                                        EventConsumer ─▶ CorrelationService
                                          (validação, dedup, correlação por traceId,
                                           log estruturado, ganchos de enriquecimento)
                                                  │
                                                  ▼
                                  Incidentes (heurística de intermitência)
```

## Requisitos

Java 25, Maven 3.9+, Docker e Docker Compose.

## Como rodar (desenvolvimento)

```bash
docker compose up -d        # PostgreSQL 17 + Kafka 4 (KRaft)
mvn spring-boot:run         # perfil padrão (dev): endpoints de ingestão e investigação
```

## Perfis e produção

O perfil padrão é conveniente para desenvolvimento local (credenciais padrão `ghosttrace/ghosttrace` em `localhost`). Em produção, execute com `--spring.profiles.active=prod`:

```bash
DB_URL=jdbc:postgresql://db-host:5432/ghosttrace \
DB_USERNAME=ghosttrace \
DB_PASSWORD=<senha-forte> \
KAFKA_BOOTSTRAP_SERVERS=broker-1:9092 \
java -jar target/ghosttrace-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

Sem essas variáveis o serviço **não sobe** (aborta com erro claro), e a senha de desenvolvimento é rejeitada explicitamente (`ProductionGuard`). Em produção o Actuator expõe apenas `health`, sem detalhes.

## Endpoints principais

| Método | Caminho | Descrição |
|---|---|---|
| POST | `/api/v1/events` | Registra um evento e publica no Kafka. Corpo: `EventRequest` (JSON). |
| GET | `/api/v1/incidents?status=OPEN` | Lista incidentes detectados (filtro opcional por status). |
| GET | `/api/v1/incidents/{id}` | Detalhe do incidente. |
| PATCH | `/api/v1/incidents/{id}/status` | Atualiza status (`OPEN`, `INVESTIGATING`, `RESOLVED`). |
| GET | `/api/v1/incidents/{id}/timeline` | Sequência reconstruída por trace, com contagens e janela total. |
| POST | `/api/v1/incidents/{id}/replay` | Registra o cenário de reprodução (sem execução real). |
| GET | `/api/v1/incidents/{id}/report` | Relatório técnico em Markdown. |
| GET | `/actuator/health` | Saúde do serviço. |

## Exemplo de evento

```json
{
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "spanId": "00f067aa0ba902b7",
  "parentSpanId": null,
  "serviceName": "checkout-api",
  "environment": "production",
  "eventType": "EXCEPTION",
  "severity": "ERROR",
  "operation": "POST /checkout",
  "message": "Timeout ao reservar estoque",
  "exceptionType": "java.util.concurrent.TimeoutException",
  "httpStatus": 500,
  "durationMs": 1500,
  "attributes": { "orderId": "ord-9182", "region": "sa-east-1" },
  "occurredAt": "2026-11-26T10:15:30Z"
}
```

Campos obrigatórios: `traceId` e `serviceName`. `eventType` e `severity` recebem defaults (`EVENT`, `INFO`) e campos longos são truncados aos limites do schema.

## Processamento assíncrono

O consumidor do tópico `ghosttrace.events` valida o evento, identifica duplicados (`traceId+serviço+tipo+instante`), persiste apenas eventos inéditos (de produtores diretos ao Kafka — o que a API já gravou não é duplicado), correlaciona o trace completo por `traceId` e registra `event=correlated` com contadores. Regras futuras de enriquecimento entram pela interface `EventEnricher` (nenhuma registrada por padrão).

Falhas: mensagens ilegíveis são neutralizadas (`ErrorHandlingDeserializer`); falhas de processamento são reprocessadas 2 vezes (backoff de 1 s) e, persistindo o erro, descartadas com log de auditoria (topic/partition/offset/causa). A cópia durável no PostgreSQL é a fonte de verdade — nenhuma falha de Kafka resulta em perda de dados de investigação.

## Testes

`mvn test` — inclui round-trip real contra broker Kafka embutido (`spring-kafka-test`) e testes unitários de ingestão, correlação, deduplicação e detecção. Resultados e cobertura por suíte: `STATUS.md`.

## Estado do projeto

Veja `STATUS.md` e `ARCHITECTURE.md` (seção “Limitações conhecidas”). Em resumo: replay registra o cenário sem executá-lo; a detecção é heurística por fingerprint (sem modelos estatísticos); a API não tem autenticação (pressupõe rede protegida).

## Licença

A definir por allyxzs.
