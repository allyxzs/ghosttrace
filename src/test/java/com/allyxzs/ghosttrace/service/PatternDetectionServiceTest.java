package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PatternDetectionServiceTest {

    @Test
    void twoErrorsInsideWindowOpenIncident() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);

        Instant now = Instant.now();
        when(events.findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(eq("fp-1"), any(Instant.class), any(Instant.class)))
                .thenReturn(List.of(event("t1", now.minusSeconds(20)), event("t2", now)));
        when(incidents.findByFingerprint("fp-1")).thenReturn(Optional.empty());

        UUID id = UUID.randomUUID();
        when(events.countByFingerprint("fp-1")).thenReturn(2L);
        when(incidents.save(any(Incident.class))).thenAnswer(inv -> {
            Incident i = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(i, "id", id);
            return i;
        });

        PatternDetectionService service = new PatternDetectionService(events, incidents, 2, 30);

        UUID incidentId = service.onNewError("fp-1", now);

        assertThat(incidentId).isEqualTo(id);
        verify(incidents).save(any(Incident.class));
    }

    @Test
    void singleErrorDoesNotOpenIncident() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);

        when(events.findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(eq("fp-1"), any(Instant.class), any(Instant.class)))
                .thenReturn(List.of(event("t1", Instant.now())));

        PatternDetectionService service = new PatternDetectionService(events, incidents, 2, 30);

        assertThat(service.onNewError("fp-1", Instant.now())).isNull();
        verify(incidents, never()).save(any());
    }

    @Test
    void errorsOutsideWindowDoNotOpenIncident() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);

        Instant now = Instant.now();
        when(events.findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(eq("fp-1"), any(Instant.class), any(Instant.class)))
                .thenReturn(List.of(event("t1", now.minusSeconds(20))));

        PatternDetectionService service = new PatternDetectionService(events, incidents, 2, 30);

        assertThat(service.onNewError("fp-1", Instant.now())).isNull();
        verify(incidents, never()).save(any());
        verify(events).findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(anyString(), any(Instant.class), any(Instant.class));
    }

    private CapturedEvent event(String traceId, Instant at) {
        CapturedEvent e = new CapturedEvent();
        e.setTraceId(traceId);
        e.setServiceName("checkout-api");
        e.setEventType("EXCEPTION");
        e.setSeverity("ERROR");
        e.setExceptionType("java.util.concurrent.TimeoutException");
        e.setFingerprint("fp-1");
        e.setOccurredAt(at);
        e.setReceivedAt(at);
        return e;
    }
}
