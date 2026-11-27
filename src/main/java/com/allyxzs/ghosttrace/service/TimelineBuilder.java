package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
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

@Service
public class TimelineBuilder {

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

        List<CapturedEvent> incidentEvents = events.findByFingerprintOrderByOccurredAtAsc(incident.getFingerprint());
        if (incidentEvents.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Nenhum evento para este incidente");
        }

        List<String> traceIds = incidentEvents.stream()
                .map(CapturedEvent::getTraceId)
                .distinct()
                .toList();

        List<CapturedEvent> correlated = traceIds.stream()
                .flatMap(traceId -> events.findByTraceIdOrderByOccurredAtAsc(traceId).stream())
                .distinct()
                .sorted(Comparator.comparing(CapturedEvent::getOccurredAt))
                .toList();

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
                traceIds.size(), steps.size(), span, new ArrayList<>(byTrace.values()), steps);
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
                           int traceCount, int stepCount, Duration span,
                           List<List<TraceSummary>> traces, List<Step> steps) {
    }
}
