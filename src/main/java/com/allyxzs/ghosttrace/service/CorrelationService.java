package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Processamento real dos eventos recebidos pelo consumidor Kafka.
 *
 * Etapas: normalização e validação; identificação de duplicados
 * (traceId + serviço + tipo de evento + timestamp — mensagens republicadas ou
 * reentregues são ignoradas na persistência, sem duplicar o que a API já
 * gravou); persistência apenas de eventos inéditos (produtores diretos ao
 * Kafka); correlação por traceId com log estruturado do panorama do trace;
 * ganchos de enriquecimento ({@link EventEnricher}) preparados para regras
 * futuras, com falha isolada — um enriquecedor quebrado não interrompe o
 * processamento.
 *
 * Exceções de processamento (ex.: banco indisponível) se propagam para o
 * {@code DefaultErrorHandler}, que reaplica a mensagem com backoff e, esgotadas
 * as tentativas, o descarta com log de auditoria. A cópia durável no
 * PostgreSQL preserva o dado para reprocessamento manual.
 */
@Service
public class CorrelationService {

    private static final Logger log = LoggerFactory.getLogger(CorrelationService.class);

    private final CapturedEventRepository events;
    private final EventPersistenceService persistence;
    private final PatternDetectionService detection;
    private final List<EventEnricher> enrichers;

    public CorrelationService(CapturedEventRepository events,
                              EventPersistenceService persistence,
                              PatternDetectionService detection,
                              ObjectProvider<EventEnricher> enrichers) {
        this.events = events;
        this.persistence = persistence;
        this.detection = detection;
        this.enrichers = enrichers.orderedStream().toList();
    }

    public void process(EventRequest raw) {
        EventRequest event = EventSanitizer.sanitize(raw);
        if (event == null || isBlank(event.traceId()) || isBlank(event.serviceName())) {
            log.warn("event=rejected reason=missing_required_fields");
            return;
        }

        String fingerprint = EventSanitizer.fingerprintOf(event);
        boolean alreadyPersisted = events.existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(
                event.traceId(), event.serviceName(), event.eventType(), event.occurredAt());

        if (!alreadyPersisted) {
            persistence.persist(event, fingerprint);
            if (EventSanitizer.isError(event.severity())) {
                // Produtores diretos ao Kafka também alimentam a detecção —
                // antes, só eventos vindos da API abriam incidente.
                detection.onNewError(fingerprint, event.occurredAt());
            }
        }

        List<CapturedEvent> trace = events.findByTraceIdOrderByOccurredAtAsc(event.traceId());
        long errorsInTrace = trace.stream()
                .filter(e -> EventSanitizer.isError(e.getSeverity()))
                .count();
        long servicesInTrace = trace.stream()
                .map(CapturedEvent::getServiceName)
                .distinct()
                .count();

        runEnrichers(event, trace);

        log.info("event=correlated traceId={} fingerprint={} service={} eventType={} severity={} "
                        + "persistedNow={} eventsInTrace={} servicesInTrace={} errorsInTrace={}",
                event.traceId(), fingerprint, event.serviceName(), event.eventType(), event.severity(),
                !alreadyPersisted, trace.size(), servicesInTrace, errorsInTrace);
    }

    private void runEnrichers(EventRequest event, List<CapturedEvent> trace) {
        for (EventEnricher enricher : enrichers) {
            try {
                enricher.enrich(event, trace);
            } catch (RuntimeException e) {
                log.warn("event=enricher_failed enricher={}", enricher.name(), e);
            }
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
