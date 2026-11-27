package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumidor do tópico de eventos. Delega ao {@link CorrelationService} o
 * processamento real (validação, deduplicação, persistência de inéditos,
 * correlação por traceId e enriquecimento).
 *
 * Tratamento de falhas: exceções são registradas em log estruturado e
 * relançadas para acionar a política de recuperação do {@code KafkaConfig}
 * (2 novas tentativas com backoff de 1 s; depois, descarte auditado com
 * topic/partition/offset). Mensagens ilegíveis nunca travam o poll graças ao
 * {@code ErrorHandlingDeserializer}.
 */
@Component
public class EventConsumer {

    private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

    private final CorrelationService correlation;

    public EventConsumer(CorrelationService correlation) {
        this.correlation = correlation;
    }

    @KafkaListener(topics = "${ghosttrace.kafka.topic}", groupId = "ghosttrace-consumer")
    public void onEvent(EventRequest event) {
        String traceId = event != null ? event.traceId() : null;
        try {
            correlation.process(event);
        } catch (RuntimeException e) {
            log.error("event=processing_failed traceId={} action=retry_then_discard", traceId, e);
            throw e;
        }
    }
}
