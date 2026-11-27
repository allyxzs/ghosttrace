# STATUS do GhostTrace — 2026-11-26

## Como executar os testes

`mvn test` (Java 25, Maven 3.9+). Nenhum perfil ou serviço externo necessário: o round-trip Kafka usa broker embutido (`spring-kafka-test`); os demais testes usam Mockito.

## Testes executados e resultados reais

**Nenhum teste foi executado.** Este ambiente não possui Maven/Java para rodar a suíte, e o projeto não foi compilado nesta sessão. A suíte foi ampliada e revisada estaticamente, mas os resultados abaixo são os **esperados**, não observados:

| Suíte | Cobre | Resultado |
|---|---|---|
| `EventSanitizerTest` | normalização, defaults, truncamento, determinismo do fingerprint | **não executado** |
| `IngestionServiceTest` | persistência+publicação, chave fingerprint, Kafka indisponível, detecção disparada, validação | **não executado** |
| `CorrelationServiceTest` | deduplicação, persistência de inéditos, rejeição de inválidos, isolamento de enriquecedor, nulo | **não executado** |
| `EventConsumerTest` | delegação, relançamento para política de retry, nulo | **não executado** |
| `KafkaSerializationTest` | round-trip com mapper compartilhado, poison pill → nulo | **não executado** |
| `KafkaRoundTripEmbeddedTest` | round-trip real (broker embutido): publicação, chave, consumo, Instant | **não executado** |
| `KafkaUnavailableTest` | falha de conexão fail-fast (broker ausente) | **não executado** |
| `PatternDetectionServiceTest` | janela, limiar, corrida de criação | **não executado** |

Ao rodar `mvn test`, preencha os resultados reais nesta tabela antes de publicar.

## Testes não executados e motivos

Todos, conforme acima: ausência de Maven/Java 25 no ambiente desta sessão. Especificamente, o round-trip embutido e o teste de Kafka indisponível exigem execução real do broker embutido, o que não é possível sem build.

## Implementado (verificado estaticamente)

- API de ingestão com sanitização/validação e cópia durável antes da publicação.
- Contrato Kafka simétrico (mesmo mapper, `EventRequest` tipado, chave fingerprint, produtor idempotente `acks=all`).
- Consumidor com processamento real: validação, deduplicação, persistência de inéditos, correlação por `traceId`, log estruturado, gancho de enriquecimento.
- Recuperação: `ErrorHandlingDeserializer`, `DefaultErrorHandler` (2 retries, descarte auditado).
- Migrations Flyway consistentes com as entidades (incl. índice composto da deduplicação).
- Perfil `prod` com credenciais obrigatórias, `ProductionGuard`, Actuator mínimo.
- Handler global de erros (corpo ilegível, tipo inválido, `IllegalArgumentException`).

## Planejado / parcial (não declarar como concluído)

- Execução real do replay (hoje: cenário registrado, sem execução).
- Detecção estatística e correlação entre fingerprints distintos.
- Autenticação/autorização na API.
- Cache de traces recentes no consumidor.
- Execução controlada em produção ainda não validada (o perfil `prod` existe, mas o serviço não rodou sob ele nesta sessão).
