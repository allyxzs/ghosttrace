package com.allyxzs.ghosttrace.repository;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CapturedEventRepository extends JpaRepository<CapturedEvent, UUID> {

    List<CapturedEvent> findByFingerprintOrderByOccurredAtAsc(String fingerprint);

    List<CapturedEvent> findByFingerprintOrderByOccurredAtAsc(String fingerprint, Pageable pageable);

    List<CapturedEvent> findByTraceIdOrderByOccurredAtAsc(String traceId);

    List<CapturedEvent> findByTraceIdInOrderByOccurredAtAsc(Collection<String> traceIds);

    List<CapturedEvent> findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(
            String fingerprint, Instant from, Instant to);

    boolean existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(String traceId, String serviceName,
                                                                   String eventType, Instant occurredAt);

    Optional<CapturedEvent> findFirstByTraceIdAndServiceNameAndEventTypeAndOccurredAtOrderByReceivedAtAsc(
            String traceId, String serviceName, String eventType, Instant occurredAt);

    long countByFingerprint(String fingerprint);

    long countBySeverityInAndOccurredAtAfter(Collection<String> severities, Instant after);

    @Query("select e.severity, count(e) from CapturedEvent e group by e.severity")
    List<Object[]> countBySeverity();

    @Query("select e.serviceName, count(e) from CapturedEvent e group by e.serviceName order by count(e) desc")
    List<Object[]> countByService(Pageable pageable);

    @Query("""
            select e from CapturedEvent e
            where (:traceId is null or e.traceId = :traceId)
              and (:serviceName is null or lower(e.serviceName) like lower(concat('%', :serviceName, '%')))
              and (:severity is null or e.severity = :severity)
              and (:fingerprint is null or e.fingerprint = :fingerprint)
            order by e.occurredAt desc
            """)
    List<CapturedEvent> search(@Param("traceId") String traceId,
                               @Param("serviceName") String serviceName,
                               @Param("severity") String severity,
                               @Param("fingerprint") String fingerprint,
                               Pageable pageable);
}
