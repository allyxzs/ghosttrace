package com.allyxzs.ghosttrace.repository;

import com.allyxzs.ghosttrace.domain.Incident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {

    Optional<Incident> findByFingerprint(@Param("fingerprint") String fingerprint);

    List<Incident> findByStatusOrderByLastSeenAtDesc(String status);

    List<Incident> findAllByOrderByLastSeenAtDesc();
}
