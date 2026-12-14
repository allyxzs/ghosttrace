package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Ingestão síncrona pela API HTTP.
 *
 * Fluxo: normaliza o payload ({@link EventSanitizer}), valida campos
 * obrigatórios, persiste a cópia durável no PostgreSQL
 * ({@link EventPersistenceService}) e publica o mesmo objeto normalizado no
 * Kafka com o fingerprint como chave. O produtor serializa o objeto
 * {@link EventRequest} como JSON plano — o mesmo contrato esperado pelo
 * consumidor ({@code KafkaConfig}).
 *
 * Idempotência: reenviar o mesmo evento (mesmo traceId + serviço + tipo +
 * instante, o mesmo critério de deduplicação do consumidor) devolve o
 * registro existente com {@code duplicate=true} em vez de gravar de novo —
 * retry de cliente não infla a contagem de ocorrências.
 *
 * Resiliência: falha de publicação no Kafka ou de detecção nunca derruba a
 * ingestão depois que a cópia durável foi gravada; o aviso fica em log
 * estruturado e a resposta continua 202.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final EventPersistenceService persistence;
    private final CapturedEventRepository events;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final PatternDetectionService detection;
    private final String eventTopic;

    public IngestionService(EventPersistenceService persistence,
                            CapturedEventRepository events,
                            KafkaTemplate<String, Object> kafkaTemplate,
                            PatternDetectionService detection,
                            @Value("${ghosttrace.kafka.topic}") String eventTopic) {
        this.persistence = persistence;
        this.events = events;
        this.kafkaTemplate = kafkaTemplate;
        this.detection = detection;
        this.eventTopic = eventTopic;
    }

    public IngestionResult ingest(EventRequest request) {
        EventRequest sanitized = EventSanitizer.sanitize(request);
        validate(sanitized);
        String fingerprint = EventSanitizer.fingerprintOf(sanitized);

        var existing = events.findFirstByTraceIdAndServiceNameAndEventTypeAndOccurredAtOrderByReceivedAtAsc(
                sanitized.traceId(), sanitized.serviceName(), sanitized.eventType(), sanitized.occurredAt());
        if (existing.isPresent()) {
            log.info("event=ingest_duplicate traceId={} eventId={}", sanitized.traceId(), existing.get().getId());
            return new IngestionResult(existing.get().getId(), fingerprint, null, false, true);
        }

        CapturedEvent saved = persistence.persist(sanitized, fingerprint);
        publish(saved, sanitized, fingerprint);

        UUID incidentId = null;
        if (EventSanitizer.isError(sanitized.severity())) {
            try {
                incidentId = detection.onNewError(fingerprint, sanitized.occurredAt());
            } catch (RuntimeException e) {
                // O evento já está durável; detecção é derivada e pode ser
                // refeita no próximo erro. Não transformar em 500 (o retry
                // do cliente duplicaria o evento).
                log.warn("event=detection_failed traceId={} fingerprint={}", sanitized.traceId(), fingerprint, e);
            }
        }

        return new IngestionResult(saved.getId(), fingerprint, incidentId, incidentId != null, false);
    }

    private void publish(CapturedEvent saved, EventRequest sanitized, String fingerprint) {
        try {
            kafkaTemplate.send(eventTopic, fingerprint, sanitized)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.warn("event=kafka_publish_failed traceId={} action=kept_durable_copy",
                                    saved.getTraceId(), ex);
                        }
                    });
        } catch (RuntimeException e) {
            log.warn("event=kafka_publish_failed traceId={} action=kept_durable_copy",
                    saved.getTraceId(), e);
        }
    }

    private void validate(EventRequest event) {
        if (event == null) {
            throw new IllegalArgumentException("Evento não pode ser nulo");
        }
        if (event.traceId() == null || event.traceId().isBlank()) {
            throw new IllegalArgumentException("traceId é obrigatório");
        }
        if (event.serviceName() == null || event.serviceName().isBlank()) {
            throw new IllegalArgumentException("serviceName é obrigatório");
        }
    }

    public record EventRequest(
            @jakarta.validation.constraints.NotBlank String traceId,
            String spanId,
            String parentSpanId,
            @jakarta.validation.constraints.NotBlank String serviceName,
            String environment,
            String eventType,
            String severity,
            String operation,
            String message,
            String exceptionType,
            Integer httpStatus,
            Long durationMs,
            java.util.Map<String, Object> attributes,
            java.time.Instant occurredAt) {
    }

    public record IngestionResult(UUID eventId, String fingerprint, UUID incidentId,
                                  boolean incidentDetected, boolean duplicate) {
    }
}
