package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Regressões e novidades da 0.2.0. */
class GhostTrace020Test {

    // ---------- EventSanitizer ----------

    @Test
    void sanitizerTrimsAndNormalizesCaseSoDedupMatches() {
        EventRequest a = EventSanitizer.sanitize(req(" t1 ", " exception ", " error "));
        EventRequest b = EventSanitizer.sanitize(req("t1", "EXCEPTION", "ERROR"));
        assertThat(a.traceId()).isEqualTo("t1");
        assertThat(a.eventType()).isEqualTo(b.eventType());
        assertThat(a.severity()).isEqualTo("ERROR");
        assertThat(EventSanitizer.isError(a.severity())).isTrue();
    }

    @Test
    void sanitizerStripsControlCharsAgainstLogForging() {
        EventRequest s = EventSanitizer.sanitize(new EventRequest(
                "t1\nFAKE LOG", null, null, "svc\r\ninjected", null, null, null,
                null, "linha1\nlinha2", null, null, null, null, Instant.now()));
        assertThat(s.traceId()).doesNotContain("\n");
        assertThat(s.serviceName()).doesNotContain("\n").doesNotContain("\r");
        assertThat(s.message()).doesNotContain("\n");
    }

    @Test
    void sanitizerDiscardsImpossibleValuesAndClampsFuture() {
        Instant now = Instant.parse("2026-12-14T12:00:00Z");
        EventRequest s = EventSanitizer.sanitize(new EventRequest(
                "t1", null, null, "svc", null, null, null, null, null, null,
                999, -50L, null, now.plusSeconds(86400)), now);
        assertThat(s.httpStatus()).isNull();
        assertThat(s.durationMs()).isNull();
        assertThat(s.occurredAt()).isEqualTo(now);
    }

    @Test
    void sanitizerMasksSensitiveAttributesAndCapsThem() {
        Map<String, Object> attrs = new java.util.LinkedHashMap<>();
        attrs.put("password", "segredo");
        attrs.put("Authorization", "Bearer x");
        attrs.put("orderId", "ord-1");
        for (int i = 0; i < 60; i++) {
            attrs.put("k" + i, "v");
        }
        EventRequest s = EventSanitizer.sanitize(new EventRequest(
                "t1", null, null, "svc", null, null, null, null, null, null,
                null, null, attrs, Instant.now()));
        assertThat(s.attributes()).hasSize(EventSanitizer.MAX_ATTRIBUTES);
        assertThat(s.attributes().get("password")).isEqualTo("***");
        assertThat(s.attributes().get("Authorization")).isEqualTo("***");
        assertThat(s.attributes().get("orderId")).isEqualTo("ord-1");
    }

    @Test
    void truncationDoesNotSplitSurrogatePairs() {
        String emoji = "a".repeat(63) + "👻" + "b".repeat(50);
        EventRequest s = EventSanitizer.sanitize(new EventRequest(
                emoji, null, null, "svc", null, null, null, null, null, null,
                null, null, null, Instant.now()));
        assertThat(s.traceId()).hasSize(63);
        assertThat(Character.isHighSurrogate(s.traceId().charAt(62))).isFalse();
    }

    // ---------- PatternDetectionService ----------

    @Test
    void resolvedIncidentReopensAndCountIsHistoricalTotal() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);
        Instant now = Instant.now();
        when(events.findByFingerprintAndOccurredAtBetweenOrderByOccurredAtAsc(eq("fp"), any(), any()))
                .thenReturn(List.of(event(now.minusSeconds(60)), event(now)));
        when(events.countByFingerprint("fp")).thenReturn(14L);

        Incident existing = new Incident();
        ReflectionTestUtils.setField(existing, "id", UUID.randomUUID());
        existing.setFingerprint("fp");
        existing.setStatus("RESOLVED");
        existing.setResolvedAt(now.minusSeconds(3600));
        existing.setFirstSeenAt(now.minusSeconds(7200));
        existing.setLastSeenAt(now.minusSeconds(3600));
        existing.setOccurrenceCount(12);
        when(incidents.findByFingerprint("fp")).thenReturn(Optional.of(existing));
        when(incidents.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PatternDetectionService service = new PatternDetectionService(events, incidents, 2, 30);
        UUID id = service.onNewError("fp", now);

        assertThat(id).isEqualTo(existing.getId());
        assertThat(existing.getStatus()).isEqualTo("OPEN");
        assertThat(existing.getResolvedAt()).isNull();
        assertThat(existing.getOccurrenceCount()).isEqualTo(14);
        assertThat(existing.getFirstSeenAt()).isEqualTo(now.minusSeconds(7200));
    }

    @Test
    void detectionConfigIsValidated() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);
        assertThatThrownBy(() -> new PatternDetectionService(events, incidents, 1, 30))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PatternDetectionService(events, incidents, 2, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------- ReportGenerator ----------

    @Test
    void reportEscapesMarkdownInjection() {
        assertThat(ReportGenerator.escape("a|b\n# título `code`"))
                .isEqualTo("a\\|b # título \\`code\\`");
        assertThat(ReportGenerator.humanize(java.time.Duration.ofSeconds(3725)))
                .isEqualTo("1 h 2 min");
    }

    // ---------- TimelineBuilder ----------

    @Test
    void timelineCapsStepsAndFlagsTruncation() {
        IncidentRepository incidents = mock(IncidentRepository.class);
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        UUID incidentId = UUID.randomUUID();
        Incident incident = new Incident();
        ReflectionTestUtils.setField(incident, "id", incidentId);
        incident.setFingerprint("fp");
        incident.setExceptionType("java.lang.Exception");
        when(incidents.findById(incidentId)).thenReturn(Optional.of(incident));

        Instant base = Instant.parse("2026-12-14T10:00:00Z");
        List<CapturedEvent> many = new java.util.ArrayList<>();
        for (int i = 0; i < 600; i++) {
            CapturedEvent e = event(base.plusSeconds(i));
            ReflectionTestUtils.setField(e, "id", UUID.randomUUID());
            many.add(e);
        }
        when(events.findByFingerprintOrderByOccurredAtAsc(eq("fp"), any(Pageable.class)))
                .thenReturn(many.subList(0, TimelineBuilder.MAX_STEPS));
        when(events.findByTraceIdInOrderByOccurredAtAsc(any())).thenReturn(many);

        TimelineBuilder.Timeline tl = new TimelineBuilder(incidents, events).build(incidentId);
        assertThat(tl.stepCount()).isEqualTo(TimelineBuilder.MAX_STEPS);
        assertThat(tl.truncated()).isTrue();
    }

    // ---------- StatsService ----------

    @Test
    void statsAggregatesCounts() {
        CapturedEventRepository events = mock(CapturedEventRepository.class);
        IncidentRepository incidents = mock(IncidentRepository.class);
        when(events.count()).thenReturn(10L);
        when(incidents.count()).thenReturn(2L);
        when(events.countBySeverity()).thenReturn(List.of(
                new Object[]{"ERROR", 3L}, new Object[]{"INFO", 7L}));
        when(incidents.countByStatus()).thenReturn(List.<Object[]>of(new Object[]{"OPEN", 2L}));
        when(events.countByService(any(Pageable.class)))
                .thenReturn(List.<Object[]>of(new Object[]{"checkout-api", 10L}));
        when(events.countBySeverityInAndOccurredAtAfter(any(), any())).thenReturn(3L);

        StatsService.Stats stats = new StatsService(events, incidents).stats();
        assertThat(stats.totalEvents()).isEqualTo(10);
        assertThat(stats.errorsLast24h()).isEqualTo(3);
        assertThat(stats.eventsBySeverity()).containsEntry("ERROR", 3L);
        assertThat(stats.topServices().get(0).service()).isEqualTo("checkout-api");
    }

    private EventRequest req(String traceId, String type, String severity) {
        return new EventRequest(traceId, null, null, "checkout-api", "prod", type, severity,
                "POST /checkout", "boom", "java.lang.Exception", 500, 10L, null, Instant.now());
    }

    private CapturedEvent event(Instant at) {
        CapturedEvent e = new CapturedEvent();
        e.setTraceId("t1");
        e.setServiceName("checkout-api");
        e.setEventType("EXCEPTION");
        e.setSeverity("ERROR");
        e.setExceptionType("java.lang.Exception");
        e.setFingerprint("fp");
        e.setOccurredAt(at);
        e.setReceivedAt(at);
        return e;
    }
}
