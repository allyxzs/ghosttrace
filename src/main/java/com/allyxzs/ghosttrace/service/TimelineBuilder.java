package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reconstrói a sequência de eventos dos traces que contêm o fingerprint do
 * incidente. A resposta é limitada ({@link #MAX_STEPS} passos) com a flag
 * {@code truncated} — um fingerprint quente não pode derrubar a API com uma
 * timeline infinita. Os traces são buscados em uma única consulta.
 */
@Service
public class TimelineBuilder {

    public static final int MAX_STEPS = 500;
    static final int MAX_TRACES = 100;

    private final IncidentRepository incidents;
    private final CapturedEventRepository events;

    public TimelineBuilder(IncidentRepository incidents, CapturedEventRepository events) {
        this.incidents = incidents;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Timeline build(UUID incidentId) {
        Incident incident = incidents.findById(incidentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incidente não encontrado"));

        List<CapturedEvent> incidentEvents = events.findByFingerprintOrderByOccurredAtAsc(
                incident.getFingerprint(), PageRequest.of(0, MAX_STEPS));
        if (incidentEvents.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Nenhum evento para este incidente");
        }

        List<String> traceIds = incidentEvents.stream()
                .map(CapturedEvent::getTraceId)
                .distinct()
                .limit(MAX_TRACES)
                .toList();

        Map<UUID, CapturedEvent> byId = new LinkedHashMap<>();
        for (CapturedEvent event : events.findByTraceIdInOrderByOccurredAtAsc(traceIds)) {
            byId.putIfAbsent(event.getId(), event);
        }
        List<CapturedEvent> correlated = byId.values().stream()
                .sorted(Comparator.comparing(CapturedEvent::getOccurredAt))
                .toList();
        boolean truncated = correlated.size() > MAX_STEPS
                || incidentEvents.size() >= MAX_STEPS;
        if (correlated.size() > MAX_STEPS) {
            correlated = correlated.subList(0, MAX_STEPS);
        }

        Map<String, List<TraceSummary>> byTrace = new LinkedHashMap<>();
        for (CapturedEvent event : correlated) {
            byTrace.computeIfAbsent(event.getTraceId(), k -> new ArrayList<>())
                    .add(toSummary(event));
        }

        List<Step> steps = correlated.stream()
                .map(e -> new Step(
                        e.getId(),
                        e.getOccurredAt(),
                        e.getTraceId(),
                        e.getServiceName(),
                        e.getEventType(),
                        e.getSeverity(),
                        e.getOperation(),
                        e.getMessage(),
                        e.getExceptionType(),
                        e.getDurationMs(),
                        e.getHttpStatus()))
                .toList();

        Duration span = Duration.between(
                correlated.get(0).getOccurredAt(),
                correlated.get(correlated.size() - 1).getOccurredAt());

        return new Timeline(incident.getId(), incident.getFingerprint(), incident.getExceptionType(),
                traceIds.size(), steps.size(), span, truncated,
                new ArrayList<>(byTrace.values()), steps);
    }

    private TraceSummary toSummary(CapturedEvent event) {
        return new TraceSummary(event.getOccurredAt(), event.getServiceName(), event.getSeverity(), event.getMessage());
    }

    public record TraceSummary(java.time.Instant at, String service, String severity, String message) {
    }

    public record Step(UUID eventId, java.time.Instant at, String traceId, String service,
                       String eventType, String severity, String operation, String message,
                       String exceptionType, Long durationMs, Integer httpStatus) {
    }

    public record Timeline(UUID incidentId, String fingerprint, String exceptionType,
                           int traceCount, int stepCount, Duration span, boolean truncated,
                           List<List<TraceSummary>> traces, List<Step> steps) {
    }
}
