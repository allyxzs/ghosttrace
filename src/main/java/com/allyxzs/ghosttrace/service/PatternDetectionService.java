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
import java.util.UUID;

/**
 * Detecção heurística de intermitência: pelo menos
 * {@code ghosttrace.detection.min-occurrences} ocorrências do mesmo
 * fingerprint dentro de {@code ghosttrace.detection.window-minutes} minutos
 * abre (ou reabre) um incidente.
 *
 * A janela é ancorada no instante do evento que disparou a checagem — não no
 * relógio do servidor — para que eventos atrasados de produtores diretos ao
 * Kafka também sejam detectados. A contagem do incidente é o total histórico
 * do fingerprint (nunca encolhe quando a janela desliza), a primeira
 * ocorrência é a mais antiga conhecida e um incidente RESOLVED volta para
 * OPEN se a falha reaparecer: intermitência que retorna é exatamente o caso
 * que o GhostTrace existe para caçar.
 */
@Service
public class PatternDetectionService {

    private static final Logger log = LoggerFactory.getLogger(PatternDetectionService.class);

    private final CapturedEventRepository events;
    private final IncidentRepository incidents;
    private final int threshold;
    private final Duration window;

    public PatternDetectionService(CapturedEventRepository events,
                                   IncidentRepository incidents,
                                   @Value("${ghosttrace.detection.min-occurrences}") int threshold,
                                   @Value("${ghosttrace.detection.window-minutes}") long windowMinutes) {
        if (threshold < 2) {
            throw new IllegalArgumentException(
                    "ghosttrace.detection.min-occurrences deve ser >= 2 (intermitência exige repetição)");
        }
        if (windowMinutes < 1) {
            throw new IllegalArgumentException("ghosttrace.detection.window-minutes deve ser >= 1");
        }
        this.events = events;
        this.incidents = incidents;
        this.threshold = threshold;
        this.window = Duration.ofMinutes(windowMinutes);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID onNewError(String fingerprint, Instant eventAt) {
        Instant anchor = eventAt != null ? eventAt : Instant.now();
        List<CapturedEvent> recent = events.findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(
                fingerprint, anchor.minus(window), anchor);

        if (recent.size() < threshold) {
            return null;
        }

        CapturedEvent earliest = recent.get(0);
        CapturedEvent latest = recent.get(recent.size() - 1);
        try {
            Incident saved = upsertIncident(fingerprint, earliest, latest);
            log.info("event=incident_detected incidentId={} occurrences={} exception={} service={} status={}",
                    saved.getId(), saved.getOccurrenceCount(), saved.getExceptionType(),
                    saved.getServiceName(), saved.getStatus());
            return saved.getId();
        } catch (DataIntegrityViolationException e) {
            // Corrida de criação: outro fio inseriu o incidente primeiro
            // (fingerprint é único). Devolve o existente em vez de falhar.
            return incidents.findByFingerprint(fingerprint)
                    .map(existing -> {
                        log.info("event=incident_race_resolved incidentId={}", existing.getId());
                        return existing.getId();
                    })
                    .orElse(null);
        }
    }

    private Incident upsertIncident(String fingerprint, CapturedEvent earliest, CapturedEvent latest) {
        long total = events.countByFingerprint(fingerprint);
        Incident incident = incidents.findByFingerprint(fingerprint)
                .orElseGet(() -> {
                    Incident created = new Incident();
                    created.setFingerprint(fingerprint);
                    created.setExceptionType(latest.getExceptionType() != null ? latest.getExceptionType() : "unknown");
                    created.setServiceName(latest.getServiceName());
                    created.setStatus(IncidentStatus.OPEN.name());
                    created.setFirstSeenAt(earliest.getOccurredAt());
                    created.setCreatedAt(Instant.now());
                    return created;
                });
        if (incident.getFirstSeenAt() == null || earliest.getOccurredAt().isBefore(incident.getFirstSeenAt())) {
            incident.setFirstSeenAt(earliest.getOccurredAt());
        }
        if (incident.getLastSeenAt() == null || latest.getOccurredAt().isAfter(incident.getLastSeenAt())) {
            incident.setLastSeenAt(latest.getOccurredAt());
        }
        incident.setOccurrenceCount((int) Math.min(total, Integer.MAX_VALUE));
        if (IncidentStatus.RESOLVED.name().equals(incident.getStatus())) {
            incident.setStatus(IncidentStatus.OPEN.name());
            incident.setResolvedAt(null);
            log.info("event=incident_reopened fingerprint={}", fingerprint);
        }
        return incidents.save(incident);
    }
}
