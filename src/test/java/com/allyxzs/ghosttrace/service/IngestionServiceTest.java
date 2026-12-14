package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IngestionServiceTest {

    @Test
    void persistsSanitizedEventAndPublishesWithFingerprintKey() {
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        when(persistence.persist(any(), anyString()))
                .thenAnswer(inv -> {
                    com.allyxzs.ghosttrace.domain.CapturedEvent e =
                            new com.allyxzs.ghosttrace.domain.CapturedEvent();
                    e.setTraceId("trace-1");
                    org.springframework.test.util.ReflectionTestUtils.setField(e, "id", UUID.randomUUID());
                    return e;
                });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

        PatternDetectionService detection = mock(PatternDetectionService.class);
        when(detection.onNewError(anyString(), any())).thenReturn(null);

        IngestionService service = service(persistence, kafka, detection);

        IngestionService.IngestionResult result = service.ingest(request("trace-1"));

        assertThat(result.fingerprint()).hasSize(32);
        verify(persistence).persist(any(EventRequest.class), eq(result.fingerprint()));
        verify(kafka).send(eq("ghosttrace.events"), eq(result.fingerprint()), any(EventRequest.class));
    }

    @Test
    void fingerprintIsDeterministicAndIndependentOfTraceId() {
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        when(persistence.persist(any(), anyString())).thenAnswer(inv -> {
            com.allyxzs.ghosttrace.domain.CapturedEvent e =
                    new com.allyxzs.ghosttrace.domain.CapturedEvent();
            return e;
        });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

        PatternDetectionService detection = mock(PatternDetectionService.class);
        when(detection.onNewError(anyString(), any())).thenReturn(null);

        IngestionService service = service(persistence, kafka, detection);

        var e1 = service.ingest(request("trace-1"));
        var e2 = service.ingest(request("trace-2"));

        assertThat(e1.fingerprint()).isEqualTo(e2.fingerprint());
    }

    @Test
    void kafkaPublishFailureDoesNotBreakIngestion() {
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        when(persistence.persist(any(), anyString())).thenAnswer(inv -> {
            com.allyxzs.ghosttrace.domain.CapturedEvent e =
                    new com.allyxzs.ghosttrace.domain.CapturedEvent();
            e.setTraceId("trace-1");
            org.springframework.test.util.ReflectionTestUtils.setField(e, "id", UUID.randomUUID());
            return e;
        });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("broker unreachable"));

        PatternDetectionService detection = mock(PatternDetectionService.class);
        when(detection.onNewError(anyString(), any())).thenReturn(null);

        IngestionService service = service(persistence, kafka, detection);

        var result = service.ingest(request("trace-1"));

        assertThat(result.eventId()).isNotNull();
        assertThat(result.incidentDetected()).isFalse();
    }

    @Test
    void errorEventTriggersIncidentDetection() {
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        when(persistence.persist(any(), anyString())).thenAnswer(inv -> {
            com.allyxzs.ghosttrace.domain.CapturedEvent e =
                    new com.allyxzs.ghosttrace.domain.CapturedEvent();
            return e;
        });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

        PatternDetectionService detection = mock(PatternDetectionService.class);
        UUID incidentId = UUID.randomUUID();
        when(detection.onNewError(anyString(), any())).thenReturn(incidentId);

        IngestionService service = service(persistence, kafka, detection);

        var result = service.ingest(request("trace-1"));

        assertThat(result.incidentDetected()).isTrue();
        assertThat(result.incidentId()).isEqualTo(incidentId);
    }

    @Test
    void blankTraceIdIsRejected() {
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafka = mock(KafkaTemplate.class);
        PatternDetectionService detection = mock(PatternDetectionService.class);

        IngestionService service = service(persistence, kafka, detection);

        EventRequest invalid = new EventRequest(" ", null, null, "svc", null, null,
                null, null, null, null, null, null, null, Instant.now());

        assertThatThrownBy(() -> service.ingest(invalid))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private IngestionService service(EventPersistenceService persistence,
                                     KafkaTemplate<String, Object> kafka,
                                     PatternDetectionService detection) {
        com.allyxzs.ghosttrace.repository.CapturedEventRepository events =
                mock(com.allyxzs.ghosttrace.repository.CapturedEventRepository.class);
        when(events.findFirstByTraceIdAndServiceNameAndEventTypeAndOccurredAtOrderByReceivedAtAsc(
                anyString(), anyString(), anyString(), any())).thenReturn(Optional.empty());
        return new IngestionService(persistence, events, kafka, detection, "ghosttrace.events");
    }

    private EventRequest request(String traceId) {
        return new EventRequest(traceId, "span-1", null, "checkout-api", "production",
                "EXCEPTION", "ERROR", "POST /checkout", "boom",
                "java.lang.IllegalStateException", 500, 120L, null, Instant.now());
    }
}
