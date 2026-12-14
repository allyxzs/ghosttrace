package com.allyxzs.ghosttrace.repository;

import com.allyxzs.ghosttrace.domain.Incident;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {

    Optional<Incident> findByFingerprint(@Param("fingerprint") String fingerprint);

    @Query("""
            select i from Incident i
            where (:status is null or i.status = :status)
              and (:serviceName is null or lower(i.serviceName) like lower(concat('%', :serviceName, '%')))
            order by i.lastSeenAt desc
            """)
    List<Incident> search(@Param("status") String status,
                          @Param("serviceName") String serviceName,
                          Pageable pageable);

    @Query("select i.status, count(i) from Incident i group by i.status")
    List<Object[]> countByStatus();
}
