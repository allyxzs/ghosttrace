package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persistência compartilhada de eventos. Usada tanto pela API de ingestão
 * quanto pelo consumidor Kafka, garantindo o mesmo mapeamento payload →
 * entidade nos dois caminhos. O consumidor chama este serviço apenas quando o
 * evento ainda não existe no banco (mensagem de produtores diretos), evitando
 * duplicar eventos já gravados pela API.
 */
@Service
public class EventPersistenceService {

    private static final Logger log = LoggerFactory.getLogger(EventPersistenceService.class);

    private final CapturedEventRepository events;
    private final ObjectMapper objectMapper;

    public EventPersistenceService(CapturedEventRepository events, ObjectMapper objectMapper) {
        this.events = events;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public CapturedEvent persist(EventRequest request, String fingerprint) {
        CapturedEvent entity = new CapturedEvent();
        entity.setTraceId(request.traceId());
        entity.setSpanId(request.spanId());
        entity.setParentSpanId(request.parentSpanId());
        entity.setServiceName(request.serviceName());
        entity.setEnvironment(request.environment());
        entity.setEventType(request.eventType());
        entity.setSeverity(request.severity());
        entity.setOperation(request.operation());
        entity.setMessage(request.message());
        entity.setExceptionType(request.exceptionType());
        entity.setFingerprint(fingerprint);
        entity.setHttpStatus(request.httpStatus());
        entity.setDurationMs(request.durationMs());
        entity.setOccurredAt(request.occurredAt());
        entity.setReceivedAt(java.time.Instant.now());
        entity.setAttributes(toJson(request.attributes()));
        return events.save(entity);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            String json = objectMapper.writeValueAsString(value);
            if (json.length() > 16_384) {
                log.warn("event=attributes_too_large bytes={} action=stored_without_attributes", json.length());
                return null;
            }
            return json;
        } catch (JsonProcessingException e) {
            log.warn("event=attributes_serialization_failed action=stored_without_attributes");
            return null;
        }
    }
}
