package com.allyxzs.ghosttrace.config;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifica a simetria do contrato Kafka: o mesmo mapper usado por produtor e
 * consumidor deve preservar todos os campos, incluindo Instant, e o
 * ErrorHandlingDeserializer deve neutralizar payloads ilegíveis (poison pill)
 * sem lançar exceção.
 */
class KafkaSerializationTest {

    @Test
    void roundTripPreservesEventAndInstant() {
        var mapper = KafkaConfig.kafkaObjectMapper();
        JsonSerializer<Object> serializer = new JsonSerializer<>(mapper);

        EventRequest original = new EventRequest(
                "4bf92f35", "00f067aa", null, "checkout-api", "production",
                "EXCEPTION", "ERROR", "POST /checkout", "timeout",
                "java.util.concurrent.TimeoutException", 500, 1500L,
                Map.of("orderId", "ord-1"), Instant.parse("2026-11-26T10:15:30Z"));

        byte[] payload = serializer.serialize("ghosttrace.events", original);

        JsonDeserializer<EventRequest> jsonDeserializer =
                new JsonDeserializer<>(EventRequest.class, mapper);
        jsonDeserializer.ignoreTypeHeaders();
        EventRequest restored = jsonDeserializer.deserialize("ghosttrace.events", payload);

        assertThat(restored).isNotNull();
        assertThat(restored.traceId()).isEqualTo("4bf92f35");
        assertThat(restored.serviceName()).isEqualTo("checkout-api");
        assertThat(restored.exceptionType()).isEqualTo("java.util.concurrent.TimeoutException");
        assertThat(restored.occurredAt()).isEqualTo(Instant.parse("2026-11-26T10:15:30Z"));
        assertThat(restored.attributes()).containsEntry("orderId", "ord-1");
    }

    @Test
    void poisonPillYieldsNullInsteadOfException() {
        var mapper = KafkaConfig.kafkaObjectMapper();
        JsonDeserializer<EventRequest> jsonDeserializer =
                new JsonDeserializer<>(EventRequest.class, mapper);
        jsonDeserializer.ignoreTypeHeaders();
        ErrorHandlingDeserializer<EventRequest> guarded = new ErrorHandlingDeserializer<>(jsonDeserializer);

        byte[] garbage = "isto não é json".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        EventRequest result = guarded.deserialize("ghosttrace.events", garbage);

        assertThat(result).isNull();
    }
}
