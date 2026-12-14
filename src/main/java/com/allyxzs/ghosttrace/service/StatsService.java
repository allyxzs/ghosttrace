package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Panorama operacional para o dashboard e para triagem rápida via API. */
@Service
public class StatsService {

    private final CapturedEventRepository events;
    private final IncidentRepository incidents;

    public StatsService(CapturedEventRepository events, IncidentRepository incidents) {
        this.events = events;
        this.incidents = incidents;
    }

    @Transactional(readOnly = true)
    public Stats stats() {
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        for (Object[] row : events.countBySeverity()) {
            bySeverity.put((String) row[0], ((Number) row[1]).longValue());
        }
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Object[] row : incidents.countByStatus()) {
            byStatus.put((String) row[0], ((Number) row[1]).longValue());
        }
        List<ServiceCount> topServices = events.countByService(PageRequest.of(0, 10)).stream()
                .map(row -> new ServiceCount((String) row[0], ((Number) row[1]).longValue()))
                .toList();
        long errorsLast24h = events.countBySeverityInAndOccurredAtAfter(
                List.of("ERROR", "FATAL"), Instant.now().minus(24, ChronoUnit.HOURS));
        return new Stats(events.count(), incidents.count(), errorsLast24h,
                bySeverity, byStatus, topServices);
    }

    public record ServiceCount(String service, long events) {
    }

    public record Stats(long totalEvents, long totalIncidents, long errorsLast24h,
                        Map<String, Long> eventsBySeverity,
                        Map<String, Long> incidentsByStatus,
                        List<ServiceCount> topServices) {
    }
}
