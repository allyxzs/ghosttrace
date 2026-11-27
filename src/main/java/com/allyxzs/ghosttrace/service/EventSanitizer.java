package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Normalização de eventos e cálculo de fingerprint.
 *
 * Tanto a API quanto o consumidor Kafka passam o payload por
 * {@link #sanitize(EventRequest)} antes de usar, e calculam o fingerprint com
 * {@link #fingerprintOf(EventRequest)} sobre o payload já normalizado. Isso
 * garante que o fingerprint gravado no PostgreSQL, a chave da mensagem no
 * Kafka e o critério de deduplicação do consumidor sejam sempre idênticos.
 */
public final class EventSanitizer {

    private EventSanitizer() {
    }

    public static EventRequest sanitize(EventRequest in) {
        if (in == null) {
            return null;
        }
        return new EventRequest(
                truncate(in.traceId(), 64),
                truncate(in.spanId(), 32),
                truncate(in.parentSpanId(), 32),
                truncate(in.serviceName(), 120),
                truncate(in.environment(), 60),
                isBlank(in.eventType()) ? "EVENT" : truncate(in.eventType(), 40),
                isBlank(in.severity()) ? "INFO" : truncate(in.severity().toUpperCase(Locale.ROOT), 20),
                truncate(in.operation(), 200),
                truncate(in.message(), 500),
                truncate(in.exceptionType(), 250),
                in.httpStatus(),
                in.durationMs(),
                in.attributes(),
                in.occurredAt() != null ? in.occurredAt() : Instant.now());
    }

    public static String fingerprintOf(EventRequest sanitized) {
        String exceptionType = sanitized.exceptionType() != null ? sanitized.exceptionType() : "N/A";
        String operation = sanitized.operation() != null ? sanitized.operation() : "N/A";
        String serviceName = sanitized.serviceName() != null ? sanitized.serviceName() : "unknown";
        String raw = serviceName + "|" + operation + "|" + exceptionType;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
