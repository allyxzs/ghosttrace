package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.domain.IncidentStatus;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class IncidentService {

    public static final int MAX_LIMIT = 500;

    private final IncidentRepository incidents;

    public IncidentService(IncidentRepository incidents) {
        this.incidents = incidents;
    }

    @Transactional(readOnly = true)
    public List<Incident> list(IncidentStatus status, String serviceName, int limit) {
        int capped = Math.max(1, Math.min(limit, MAX_LIMIT));
        String service = serviceName == null || serviceName.isBlank() ? null : serviceName.strip();
        return incidents.search(status == null ? null : status.name(), service, PageRequest.of(0, capped));
    }

    @Transactional(readOnly = true)
    public Optional<Incident> find(UUID id) {
        return incidents.findById(id);
    }

    @Transactional
    public Incident updateStatus(UUID id, IncidentStatus status) {
        Incident incident = incidents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incidente não encontrado"));
        incident.setStatus(status.name());
        incident.setResolvedAt(status == IncidentStatus.RESOLVED ? Instant.now() : null);
        return incidents.save(incident);
    }
}
