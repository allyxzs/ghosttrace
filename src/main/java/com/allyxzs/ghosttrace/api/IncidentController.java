package com.allyxzs.ghosttrace.api;

import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.domain.IncidentStatus;
import com.allyxzs.ghosttrace.service.IncidentService;
import com.allyxzs.ghosttrace.service.ReplayService;
import com.allyxzs.ghosttrace.service.ReportGenerator;
import com.allyxzs.ghosttrace.service.TimelineBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidents;
    private final TimelineBuilder timeline;
    private final ReplayService replays;
    private final ReportGenerator reports;

    public IncidentController(IncidentService incidents, TimelineBuilder timeline,
                              ReplayService replays, ReportGenerator reports) {
        this.incidents = incidents;
        this.timeline = timeline;
        this.replays = replays;
        this.reports = reports;
    }

    @GetMapping
    public List<Incident> list(@RequestParam(required = false) IncidentStatus status,
                               @RequestParam(required = false) String service,
                               @RequestParam(defaultValue = "100") int limit) {
        return incidents.list(status, service, limit);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Incident> get(@PathVariable UUID id) {
        return incidents.find(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/status")
    public Incident updateStatus(@PathVariable UUID id,
                                 @RequestBody(required = false) Map<String, String> body) {
        String raw = body == null ? null : body.get("status");
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Informe o status (OPEN, INVESTIGATING ou RESOLVED)");
        }
        IncidentStatus status;
        try {
            status = IncidentStatus.valueOf(raw.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status inválido");
        }
        return incidents.updateStatus(id, status);
    }

    @GetMapping("/{id}/timeline")
    public TimelineBuilder.Timeline getTimeline(@PathVariable UUID id) {
        return timeline.build(id);
    }

    @PostMapping("/{id}/replay")
    public ResponseEntity<ReplayService.ReplayView> replay(@PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(replays.createReplay(id));
    }

    @GetMapping("/{id}/replays")
    public List<ReplayService.ReplayView> listReplays(@PathVariable UUID id) {
        return replays.listReplays(id);
    }

    @GetMapping(value = "/{id}/report", produces = MediaType.TEXT_MARKDOWN_VALUE + ";charset=UTF-8")
    public ResponseEntity<String> report(@PathVariable UUID id) {
        return reports.generate(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
