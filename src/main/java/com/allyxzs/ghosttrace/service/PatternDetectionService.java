package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.domain.IncidentStatus;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class PatternDetectionService {

    private static final Logger log = LoggerFactory.getLogger(PatternDetectionService.class);

    private final CapturedEventRepository events;
    private final IncidentRepository incidents;
    private final int interminenceThreshold;
    private final Duration interminenceWindow;

    public PatternDetectionService(CapturedEventRepository events,
                                   IncidentRepository incidents,
                                   @Value("${ghosttrace.detection.min-occurrences}") int interminenceThreshold,
                                   @Value("${ghosttrace.detection.window-minutes}") long interminenceWindow) {
        this.events = events;
        this.incidents = incidents;
        this.interminenceThreshold = interminenceThreshold;
        this.interminenceWindow = Duration.ofMinutes(interminenceWindow);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long onNewError(String fingerprint) {
        Instant windowStart = Instant.now().minus(interminenceWindow);
        List<CapturedEvent> recent = events.findByFingerprintAndOccurredAtAfterOrderByOccurredAtAsc(fingerprint, windowStart);

        if (recent.size() < interminenceThreshold) {
            return null;
        }

        CapturedEvent latest = recent.get(recent.size() - 1);
        try {
            Incident saved = upsertIncident(fingerprint, latest, recent.size());
            log.info("Incidente {} atualizado: {} ocorrências de {} em {}",
                    saved.getId(), saved.getOccurrenceCount(), saved.getExceptionType(), saved.getServiceName());
            return saved.getId();
        } catch (DataIntegrityViolationException e) {
            incidents.findByFingerprint(fingerprint).ifPresent(existing ->
                    log.info("Incidente {} já existe; corrida de criação resolvida", existing.getId()));
            return incidents.findByFingerprint(fingerprint).map(Incident::getId).orElse(null);
        }
    }

    private Incident upsertIncident(String fingerprint, CapturedEvent latest, int occurrences) {
        Incident incident = incidents.findByFingerprint(fingerprint)
                .orElseGet(() -> {
                    Incident created = new Incident();
                    created.setFingerprint(fingerprint);
                    created.setExceptionType(latest.getExceptionType() != null ? latest.getExceptionType() : "unknown");
                    created.setServiceName(latest.getServiceName());
                    created.setStatus(IncidentStatus.OPEN.name());
                    created.setFirstSeenAt(latest.getOccurredAt());
                    created.setCreatedAt(Instant.now());
                    return created;
                });
        incident.setOccurrenceCount(occurrences);
        incident.setLastSeenAt(latest.getOccurredAt());
        return incidents.save(incident);
    }
}
