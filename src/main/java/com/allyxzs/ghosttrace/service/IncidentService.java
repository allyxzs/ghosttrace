package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.domain.IncidentStatus;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class IncidentService {

    private final IncidentRepository incidents;

    public IncidentService(IncidentRepository incidents) {
        this.incidents = incidents;
    }

    @Transactional(readOnly = true)
    public List<Incident> list(IncidentStatus status) {
        if (status == null) {
            return incidents.findAllByOrderByLastSeenAtDesc();
        }
        return incidents.findByStatusOrderByLastSeenAtDesc(status.name());
    }

    @Transactional(readOnly = true)
    public java.util.Optional<Incident> find(java.util.UUID id) {
        return incidents.findById(id);
    }

    @Transactional
    public Incident updateStatus(java.util.UUID id, IncidentStatus status) {
        Incident incident = incidents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incidente não encontrado"));
        incident.setStatus(status.name());
        return incidents.save(incident);
    }
}
