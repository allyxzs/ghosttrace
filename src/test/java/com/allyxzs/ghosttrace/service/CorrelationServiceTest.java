package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CorrelationServiceTest {

    @Test
    void duplicateEventIsNotPersistedAgain() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        ObjectProvider<EventEnricher> enrichers = enricherProvider();

        Instant at = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        when(events.existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(
                "t1", "checkout-api", "EXCEPTION", at)).thenReturn(true);
        when(events.findByTraceIdOrderByOccurredAtAsc("t1")).thenReturn(List.of());

        CorrelationService service = new CorrelationService(events, persistence, mock(PatternDetectionService.class), enrichers);
        service.process(request("t1", at));

        verify(persistence, never()).persist(any(), anyString());
    }

    @Test
    void novelEventIsPersisted() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        ObjectProvider<EventEnricher> enrichers = enricherProvider();

        Instant at = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        when(events.existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(
                "t1", "checkout-api", "EXCEPTION", at)).thenReturn(false);
        when(events.findByTraceIdOrderByOccurredAtAsc("t1")).thenReturn(
                List.of(event("t1", "checkout-api", "ERROR", at)));

        CorrelationService service = new CorrelationService(events, persistence, mock(PatternDetectionService.class), enrichers);
        service.process(request("t1", at));

        verify(persistence).persist(any(), anyString());
    }

    @Test
    void invalidEventIsRejectedWithoutPersistence() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        ObjectProvider<EventEnricher> enrichers = enricherProvider();

        CorrelationService service = new CorrelationService(events, persistence, mock(PatternDetectionService.class), enrichers);

        service.process(new EventRequest(null, null, null, "svc", null, null, null,
                null, null, null, null, null, null, null));

        verify(persistence, never()).persist(any(), anyString());
    }

    @Test
    void enricherFailureDoesNotBreakProcessing() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        EventEnricher broken = new EventEnricher() {
            @Override
            public String name() {
                return "broken";
            }

            @Override
            public void enrich(EventRequest event, List<CapturedEvent> correlatedTrace) {
                throw new IllegalStateException("boom");
            }
        };
        ObjectProvider<EventEnricher> enrichers = enricherProvider(broken);

        Instant at = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        when(events.existsByTraceIdAndServiceNameAndEventTypeAndOccurredAt(anyString(), anyString(),
                anyString(), any(Instant.class))).thenReturn(true);
        when(events.findByTraceIdOrderByOccurredAtAsc(anyString())).thenReturn(List.of());

        CorrelationService service = new CorrelationService(events, persistence, mock(PatternDetectionService.class), enrichers);

        assertThatCode(() -> service.process(request("t1", at))).doesNotThrowAnyException();
    }

    @Test
    void nullEventDoesNotThrow() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        EventPersistenceService persistence = mock(EventPersistenceService.class);
        ObjectProvider<EventEnricher> enrichers = enricherProvider();

        CorrelationService service = new CorrelationService(events, persistence, mock(PatternDetectionService.class), enrichers);

        assertThatCode(() -> service.process(null)).doesNotThrowAnyException();
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<EventEnricher> enricherProvider(EventEnricher... values) {
        ObjectProvider<EventEnricher> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenReturn(Stream.of(values));
        return provider;
    }

    private EventRequest request(String traceId, Instant at) {
        return new EventRequest(traceId, "span", null, "checkout-api", "production",
                "EXCEPTION", "ERROR", "POST /checkout", "boom",
                "java.lang.IllegalStateException", 500, 100L, null, at);
    }

    private CapturedEvent event(String traceId, String service, String severity, Instant at) {
        CapturedEvent e = new CapturedEvent();
        e.setTraceId(traceId);
        e.setServiceName(service);
        e.setEventType("EXCEPTION");
        e.setSeverity(severity);
        e.setFingerprint("fp");
        e.setOccurredAt(at);
        e.setReceivedAt(at);
        return e;
    }
}
