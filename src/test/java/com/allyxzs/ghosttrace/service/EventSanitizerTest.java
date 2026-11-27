package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EventSanitizerTest {

    @Test
    void appliesDefaultsAndTruncatesOversizedFields() {
        String big = "x".repeat(500);
        EventRequest sanitized = EventSanitizer.sanitize(new EventRequest(
                "tr", null, null, "svc", "dev", null, "error",
                big, "msg", "java.lang.Exception", null, null, null, null));

        assertThat(sanitized.eventType()).isEqualTo("EVENT");
        assertThat(sanitized.severity()).isEqualTo("ERROR");
        assertThat(sanitized.operation()).hasSize(200);
        assertThat(sanitized.occurredAt()).isNotNull();
    }

    @Test
    void fingerprintIsDeterministicAndSensitiveToExceptionType() {
        Instant now = Instant.now();
        EventRequest a = EventSanitizer.sanitize(request("t1", "java.lang.IllegalStateException", now));
        EventRequest b = EventSanitizer.sanitize(request("t2", "java.lang.IllegalStateException", now));
        EventRequest c = EventSanitizer.sanitize(request("t3", "java.lang.NullPointerException", now));

        assertThat(EventSanitizer.fingerprintOf(a)).isEqualTo(EventSanitizer.fingerprintOf(b));
        assertThat(EventSanitizer.fingerprintOf(a)).isNotEqualTo(EventSanitizer.fingerprintOf(c));
        assertThat(EventSanitizer.fingerprintOf(a)).hasSize(32);
    }

    @Test
    void sanitizeNullReturnsNull() {
        assertThat(EventSanitizer.sanitize(null)).isNull();
    }

    private EventRequest request(String traceId, String exceptionType, Instant at) {
        return new EventRequest(traceId, "s", null, "checkout-api", "production",
                "EXCEPTION", "ERROR", "POST /checkout", "boom",
                exceptionType, 500, 120L, null, at);
    }
}
