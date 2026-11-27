package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.Executor;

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
 * Resiliência: falha de publicação no Kafka nunca derruba a ingestão; a cópia
 * durável no PostgreSQL é a fonte de verdade e o aviso fica em log
 * estruturado ({@code event=kafka_publish_failed}).
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final EventPersistenceService persistence;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final PatternDetectionService detection;
    private final Executor correlationExecutor;
    private final String eventTopic;

    public IngestionService(EventPersistenceService persistence,
                            KafkaTemplate<String, Object> kafkaTemplate,
                            PatternDetectionService detection,
                            @Qualifier("correlationExecutor") Executor correlationExecutor,
                            @Value("${ghosttrace.kafka.topic}") String eventTopic) {
        this.persistence = persistence;
        this.kafkaTemplate = kafkaTemplate;
        this.detection = detection;
        this.correlationExecutor = correlationExecutor;
        this.eventTopic = eventTopic;
    }

    public IngestionResult ingest(EventRequest request) {
        EventRequest sanitized = EventSanitizer.sanitize(request);
        validate(sanitized);
        String fingerprint = EventSanitizer.fingerprintOf(sanitized);

        CapturedEvent saved = persistence.persist(sanitized, fingerprint);
        publish(saved, sanitized);

        if (isError(sanitized)) {
            Long incidentId = detection.onNewError(fingerprint);
            if (incidentId != null) {
                return new IngestionResult(saved.getId(), fingerprint, incidentId, true);
            }
        }

        return new IngestionResult(saved.getId(), fingerprint, null, false);
    }

    private void publish(CapturedEvent saved, EventRequest sanitized) {
        try {
            kafkaTemplate.send(eventTopic, saved.getFingerprint(), sanitized)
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

    private boolean isError(EventRequest request) {
        String severity = request.severity() == null ? "" : request.severity();
        return "ERROR".equalsIgnoreCase(severity) || "FATAL".equalsIgnoreCase(severity);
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

    public record IngestionResult(UUID eventId, String fingerprint, Long incidentId, boolean incidentDetected) {
    }
}
