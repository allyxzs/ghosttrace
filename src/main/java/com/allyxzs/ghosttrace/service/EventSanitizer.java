package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalização de eventos e cálculo de fingerprint.
 *
 * Tanto a API quanto o consumidor Kafka passam o payload por
 * {@link #sanitize(EventRequest)} antes de usar, e calculam o fingerprint com
 * {@link #fingerprintOf(EventRequest)} sobre o payload já normalizado. Isso
 * garante que o fingerprint gravado no PostgreSQL, a chave da mensagem no
 * Kafka e o critério de deduplicação do consumidor sejam sempre idênticos.
 *
 * A normalização também é a fronteira de confiança da ingestão: remove
 * espaços e caracteres de controle (que permitiriam forjar linhas de log),
 * padroniza caixa de {@code eventType}/{@code severity} (sem isso o mesmo
 * evento deduplicava diferente conforme a caixa), descarta valores
 * impossíveis (status HTTP fora de 100–599, duração negativa), limita
 * relógios adiantados, mascara atributos sensíveis e limita o tamanho dos
 * atributos antes de persistir.
 */
public final class EventSanitizer {

    /** Tolerância para relógio do produtor adiantado em relação ao servidor. */
    static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);
    static final int MAX_ATTRIBUTES = 32;
    static final int MAX_ATTRIBUTE_KEY = 64;
    static final int MAX_ATTRIBUTE_VALUE = 512;
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "secret", "token", "authorization",
            "api-key", "apikey", "api_key", "cookie", "credential", "credentials");

    private EventSanitizer() {
    }

    public static EventRequest sanitize(EventRequest in) {
        return sanitize(in, Instant.now());
    }

    static EventRequest sanitize(EventRequest in, Instant now) {
        if (in == null) {
            return null;
        }
        // Microssegundos: é a precisão do timestamptz do PostgreSQL. Sem
        // truncar, a igualdade da deduplicação (occurred_at = ?) nunca casa
        // com o valor gravado e o mesmo evento entra duas vezes.
        Instant occurredAt = (in.occurredAt() != null ? in.occurredAt() : now)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (occurredAt.isAfter(now.plus(MAX_CLOCK_SKEW))) {
            // Evento "do futuro" envenenaria a janela de detecção para sempre;
            // trata como relógio adiantado e ancora no instante de chegada.
            occurredAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        }
        return new EventRequest(
                clean(in.traceId(), 64),
                clean(in.spanId(), 32),
                clean(in.parentSpanId(), 32),
                clean(in.serviceName(), 120),
                clean(in.environment(), 60),
                isBlank(in.eventType()) ? "EVENT" : clean(in.eventType(), 40).toUpperCase(Locale.ROOT),
                isBlank(in.severity()) ? "INFO" : clean(in.severity(), 20).toUpperCase(Locale.ROOT),
                clean(in.operation(), 200),
                clean(in.message(), 500),
                clean(in.exceptionType(), 250),
                validHttpStatus(in.httpStatus()),
                validDuration(in.durationMs()),
                sanitizeAttributes(in.attributes()),
                occurredAt);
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

    /** ERROR e FATAL são os níveis que alimentam a detecção de intermitência. */
    public static boolean isError(String severity) {
        return "ERROR".equals(severity) || "FATAL".equals(severity);
    }

    private static Integer validHttpStatus(Integer status) {
        return status != null && status >= 100 && status <= 599 ? status : null;
    }

    private static Long validDuration(Long durationMs) {
        return durationMs != null && durationMs >= 0 ? durationMs : null;
    }

    private static Map<String, Object> sanitizeAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return attributes;
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : attributes.entrySet()) {
            if (clean.size() >= MAX_ATTRIBUTES) {
                break;
            }
            if (entry.getKey() == null) {
                continue;
            }
            String key = clean(entry.getKey(), MAX_ATTRIBUTE_KEY);
            if (key == null || key.isBlank()) {
                continue;
            }
            if (SENSITIVE_KEYS.contains(key.toLowerCase(Locale.ROOT))) {
                clean.put(key, "***");
            } else if (entry.getValue() instanceof String value) {
                clean.put(key, clean(value, MAX_ATTRIBUTE_VALUE));
            } else if (entry.getValue() instanceof Number || entry.getValue() instanceof Boolean
                    || entry.getValue() == null) {
                clean.put(key, entry.getValue());
            } else {
                // Estruturas aninhadas viram texto limitado: o JSONB não vira
                // depósito ilimitado de payload arbitrário.
                clean.put(key, clean(String.valueOf(entry.getValue()), MAX_ATTRIBUTE_VALUE));
            }
        }
        return clean;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Remove caracteres de controle (incl. quebras de linha — anti log
     * forging), apara espaços das pontas e trunca sem partir pares de
     * substituição Unicode (um emoji cortado ao meio quebraria a gravação).
     */
    static String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().strip();
        if (cleaned.length() <= max) {
            return cleaned;
        }
        int end = max;
        if (Character.isHighSurrogate(cleaned.charAt(end - 1))) {
            end--;
        }
        return cleaned.substring(0, end);
    }
}
