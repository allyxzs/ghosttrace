package com.allyxzs.ghosttrace.api;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.service.StatsService;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/** Consultas de investigação: busca de eventos e panorama operacional. */
@RestController
@RequestMapping("/api/v1")
public class InvestigationController {

    static final int MAX_LIMIT = 500;

    private final CapturedEventRepository events;
    private final StatsService stats;

    public InvestigationController(CapturedEventRepository events, StatsService stats) {
        this.events = events;
        this.stats = stats;
    }

    @GetMapping("/events")
    public List<CapturedEvent> searchEvents(
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) String service,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String fingerprint,
            @RequestParam(defaultValue = "100") int limit) {
        int capped = Math.max(1, Math.min(limit, MAX_LIMIT));
        return events.search(blankToNull(traceId), blankToNull(service),
                severity == null || severity.isBlank() ? null : severity.strip().toUpperCase(Locale.ROOT),
                blankToNull(fingerprint), PageRequest.of(0, capped));
    }

    @GetMapping("/stats")
    public StatsService.Stats stats() {
        return stats.stats();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
