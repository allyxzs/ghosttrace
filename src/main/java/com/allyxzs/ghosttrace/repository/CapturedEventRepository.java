package com.allyxzs.ghosttrace.repository;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CapturedEventRepository extends JpaRepository<CapturedEvent, UUID> {

    List<CapturedEvent> findByFingerprintOrderByOccurredAtAsc(String fingerprint);

    List<CapturedEvent> findByTraceIdOrderByOccurredAtAsc(String traceId);

    List<CapturedEvent> findByFingerprintAndOccurredAtAfterOrderByOccurredAtAsc(String fingerprint, Instant after);

    boolean existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(String traceId, String serviceName,
                                                                   String eventType, Instant occurredAt);

    @Query("select e from CapturedEvent e where e.fingerprint = :fingerprint order by e.occurredAt asc")
    List<CapturedEvent> eventsForFingerprint(@Param("fingerprint") String fingerprint);

    @Query("select max(e.occurredAt) from CapturedEvent e where e.fingerprint = :fingerprint")
    Optional<Instant> findLastOccurredAt(@Param("fingerprint") String fingerprint);
}
