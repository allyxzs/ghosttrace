# 👻 GhostTrace

[![CI](https://github.com/allyxzs/ghosttrace/actions/workflows/ci.yml/badge.svg)](https://github.com/allyxzs/ghosttrace/actions/workflows/ci.yml)
![Java 25](https://img.shields.io/badge/Java-25-8b6cff)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-2ee6c8)
![Versão 0.2.0](https://img.shields.io/badge/vers%C3%A3o-0.2.0-ffb454)
[![Licença MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-blue)](LICENSE)

Falhas intermitentes somem quando você olha. O **GhostTrace** captura eventos com contexto
OpenTelemetry, grava a cópia durável no PostgreSQL, publica no Kafka, correlaciona os traces e
reconstrói a cena do crime — mesmo depois que o fantasma foi embora.

![Dashboard do GhostTrace](docs/assets/cover.png)

![Demonstração](docs/assets/demo.gif)

## O que ele faz

- **Ingestão idempotente** — `POST /api/v1/events` normaliza, mascara atributos sensíveis
  (`password`, `token`, `authorization`…), grava no PostgreSQL e publica no Kafka com o
  fingerprint como chave. Reenviar o mesmo evento devolve `duplicate: true` sem inflar contagem.
- **Detecção de intermitência** — mesmo fingerprint repetido dentro da janela abre um incidente;
  se a falha voltar depois de resolvida, o incidente **reabre**. Vale para a API e para
  produtores diretos ao Kafka.
- **Timeline reconstruída** — sequência de todos os traces do incidente, com limite de segurança
  e flag `truncated`.
- **Relatório técnico em Markdown** — com escape de injeção (um `|` na mensagem não quebra a tabela).
- **Replay registrado** — cenário de reprodução serializado (sem execução real de chamadas).
- **Dashboard embutido** — em `/`, identidade "espectro noturno", sem fontes externas; se a API
  estiver fora do ar, entra em modo demonstração com dados de exemplo rotulados.
- **Busca e estatísticas** — `GET /api/v1/events` (trace/serviço/severidade/fingerprint) e
  `GET /api/v1/stats`.

![Timeline reconstruída](docs/assets/timeline.png)

## Como rodar

Requisitos: Java 25, Maven 3.9+, Docker e Docker Compose.

```bash
docker compose up -d --build   # PostgreSQL 17 + Kafka 4 (KRaft) + GhostTrace
# dashboard: http://localhost:8080/
```

Ou só a infraestrutura, rodando a aplicação local:

```bash
docker compose up -d postgres kafka
mvn spring-boot:run
```

Portas do compose são ligadas só em `127.0.0.1`.

## Exemplo

```bash
curl -X POST localhost:8080/api/v1/events -H 'Content-Type: application/json' -d '{
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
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
  "occurredAt": "2026-12-14T10:15:30Z"
}'
# → 202 {"eventId":"…","fingerprint":"…","incidentId":null,"incidentDetected":false,"duplicate":false}
```

Campos obrigatórios: `traceId` e `serviceName`. `eventType`/`severity` ganham defaults
(`EVENT`/`INFO`) e são normalizados (caixa, espaços, caracteres de controle); valores
impossíveis (status fora de 100–599, duração negativa, relógio muito adiantado) são
descartados/ancorados na chegada.

## Endpoints

| Método | Caminho | Descrição |
|---|---|---|
| POST | `/api/v1/events` | Registra evento (idempotente) e publica no Kafka |
| GET | `/api/v1/events?traceId=&service=&severity=&fingerprint=&limit=` | Busca eventos |
| GET | `/api/v1/stats` | Totais, erros 24 h, por severidade/status, top serviços |
| GET | `/api/v1/incidents?status=&service=&limit=` | Lista incidentes (limit ≤ 500) |
| GET | `/api/v1/incidents/{id}` | Detalhe do incidente |
| PATCH | `/api/v1/incidents/{id}/status` | `OPEN` / `INVESTIGATING` / `RESOLVED` (grava `resolvedAt`) |
| GET | `/api/v1/incidents/{id}/timeline` | Timeline reconstruída (≤ 500 passos) |
| POST | `/api/v1/incidents/{id}/replay` | Registra cenário de reprodução |
| GET | `/api/v1/incidents/{id}/replays` | Replays registrados |
| GET | `/api/v1/incidents/{id}/report` | Relatório técnico em Markdown |
| GET | `/actuator/health` | Saúde do serviço |

Erros sempre em JSON `{"error":"…"}` sem stacktrace.

## Arquitetura

Detalhes em [`ARCHITECTURE.md`](ARCHITECTURE.md); estado e verificação em
[`STATUS.md`](STATUS.md); histórico em [`CHANGELOG.md`](CHANGELOG.md).

```
Aplicação instrumentada (OTel) ──▶ POST /api/v1/events
                                        │
                                        ├─▶ PostgreSQL (cópia durável, fonte de verdade)
                                        └─▶ Kafka (ghosttrace.events, chave: fingerprint)
                                                  │
                                                  ▼
                                        EventConsumer ─▶ CorrelationService
                                          (validação, dedup, correlação, detecção)
                                                  │
                                                  ▼
                                  Incidentes (heurística de intermitência)
```

Falhas: mensagens ilegíveis são neutralizadas (`ErrorHandlingDeserializer`); falhas de
processamento são reprocessadas 2 vezes (backoff de 1 s) e depois descartadas com log de
auditoria. Broker fora do ar não segura a API (`max.block.ms` de 5 s) nem derruba a ingestão —
a cópia durável já foi gravada.

## Produção

```bash
DB_URL=jdbc:postgresql://db-host:5432/ghosttrace \
DB_USERNAME=ghosttrace \
DB_PASSWORD=<segredo> \
KAFKA_BOOTSTRAP_SERVERS=broker-1:9092 \
java -jar target/ghosttrace-0.2.0.jar --spring.profiles.active=prod
```

Sem essas variáveis o serviço **não sobe**; a senha de desenvolvimento é rejeitada
explicitamente (`ProductionGuard`, antes de o servidor aceitar requisições) e o Actuator
expõe apenas `health`, sem detalhes.

## Testes

```bash
make verify   # mvn -B verify
```

Unitários (sanitização, detecção, correlação, relatório, timeline, stats), integração ponta a
ponta da API sobre H2 e round-trip real contra broker Kafka embutido. Resultados reais e
limites: [`STATUS.md`](STATUS.md).

![Testes](docs/assets/terminal.png)

## Limites honestos

- Replay **registra** o cenário; não executa chamadas reais.
- Detecção é heurística por fingerprint — sem modelos estatísticos nem correlação entre
  fingerprints distintos.
- A API não tem autenticação: pressupõe rede protegida (gateway com auth na frente para
  exposição pública).
- A deduplicação usa `traceId + serviço + tipo + instante`; dois eventos legítimos idênticos
  no mesmo microssegundo contam como um.

## Licença

[MIT](LICENSE) © allyson (allyxzs)
