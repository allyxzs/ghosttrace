package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.domain.Replay;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import com.allyxzs.ghosttrace.repository.ReplayRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReplayService {

    private final IncidentRepository incidents;
    private final CapturedEventRepository events;
    private final ReplayRepository replays;
    private final ObjectMapper objectMapper;

    public ReplayService(IncidentRepository incidents, CapturedEventRepository events,
                         ReplayRepository replays, ObjectMapper objectMapper) {
        this.incidents = incidents;
        this.events = events;
        this.replays = replays;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ReplayView createReplay(UUID incidentId) {
        Incident incident = incidents.findById(incidentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incidente não encontrado"));

        List<CapturedEvent> incidentEvents = events.findByFingerprintOrderByOccurredAtAsc(incident.getFingerprint());
        if (incidentEvents.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Nenhum evento para este incidente");
        }

        CapturedEvent trigger = incidentEvents.get(incidentEvents.size() - 1);

        Map<String, Object> scenario = new LinkedHashMap<>();
        scenario.put("incidentId", incident.getId().toString());
        scenario.put("triggerService", trigger.getServiceName());
        scenario.put("triggerOperation", trigger.getOperation());
        scenario.put("exceptionType", trigger.getExceptionType());

        List<Map<String, Object>> steps = new ArrayList<>();
        for (CapturedEvent event : incidentEvents) {
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("traceId", event.getTraceId());
            step.put("service", event.getServiceName());
            step.put("operation", event.getOperation());
            step.put("attributes", event.getAttributes());
            steps.add(step);
        }
        scenario.put("steps", steps);

        String scenarioJson = toJson(scenario);

        Replay replay = new Replay();
        replay.setIncident(incident);
        replay.setStatus(ReplayStatus.REGISTERED.name());
        replay.setScenarioJson(scenarioJson);
        replay.setCreatedAt(java.time.Instant.now());
        Replay saved = replays.save(replay);

        return new ReplayView(saved.getId(), incident.getId(), saved.getStatus(), scenario);
    }

    private String toJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Não foi possível serializar o cenário", e);
        }
    }

    public record ReplayView(UUID replayId, UUID incidentId, String status, Map<String, Object> scenario) {
    }

    public enum ReplayStatus {
        REGISTERED,
        RUNNING,
        COMPLETED,
        FAILED
    }
}
