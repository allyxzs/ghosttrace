package com.allyxzs.ghosttrace.repository;

import com.allyxzs.ghosttrace.domain.Replay;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReplayRepository extends JpaRepository<Replay, UUID> {

    List<Replay> findByIncidentIdOrderByCreatedAtDesc(UUID incidentId, Pageable pageable);
}
