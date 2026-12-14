package com.allyxzs.ghosttrace.config;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Round-trip real contra um broker Kafka embutido (spring-kafka-test),
 * usando exatamente os serializadores do contrato do KafkaConfig:
 * produtor JsonSerializer + consumidor ErrorHandlingDeserializer(JsonDeserializer),
 * chave = fingerprint. Cobre publicação, consumo e preservação de Instant.
 */
class KafkaRoundTripEmbeddedTest {

    private static EmbeddedKafkaBroker broker;
    private static KafkaProducer<String, Object> producer;
    private static KafkaConsumer<String, EventRequest> consumer;

    @BeforeAll
    static void setUp() {
        broker = new EmbeddedKafkaKraftBroker(1, 1);
        broker.afterPropertiesSet();

        Map<String, Object> producerProps =
                KafkaTestUtils.producerProps(broker);
        producerProps.put(ProducerConfig.ACKS_CONFIG, "all");
        producerProps.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        producer = new KafkaProducer<>(producerProps,
                new StringSerializer(), new JsonSerializer<>(KafkaConfig.kafkaObjectMapper()));

        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(
                "ghosttrace-it-" + UUID.randomUUID(), "true", broker);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        JsonDeserializer<EventRequest> jsonDeserializer =
                new JsonDeserializer<>(EventRequest.class, KafkaConfig.kafkaObjectMapper());
        jsonDeserializer.ignoreTypeHeaders();

        consumer = new KafkaConsumer<>(consumerProps,
                new StringDeserializer(), new ErrorHandlingDeserializer<>(jsonDeserializer));
        broker.consumeFromAnEmbeddedTopic(consumer, "ghosttrace.events");
    }

    @AfterAll
    static void tearDown() {
        if (producer != null) {
            producer.close();
        }
        if (consumer != null) {
            consumer.close();
        }
        if (broker != null) {
            broker.destroy();
        }
    }

    @Test
    void publishedEventIsConsumedWithSameContract() throws Exception {
        EventRequest original = new EventRequest(
                "trace-it-1", "span-it-1", null, "checkout-api", "production",
                "EXCEPTION", "ERROR", "POST /checkout", "timeout no estoque",
                "java.util.concurrent.TimeoutException", 500, 1500L,
                Map.of("orderId", "ord-9182"), Instant.parse("2026-11-26T10:15:30Z"));

        producer.send(new ProducerRecord<>("ghosttrace.events", "fp-key-123", original))
                .get(10, java.util.concurrent.TimeUnit.SECONDS);

        ConsumerRecord<String, EventRequest> received =
                KafkaTestUtils.getSingleRecord(consumer, "ghosttrace.events", Duration.ofSeconds(10));

        assertThat(received.key()).isEqualTo("fp-key-123");
        EventRequest value = received.value();
        assertThat(value).isNotNull();
        assertThat(value.traceId()).isEqualTo("trace-it-1");
        assertThat(value.serviceName()).isEqualTo("checkout-api");
        assertThat(value.exceptionType()).isEqualTo("java.util.concurrent.TimeoutException");
        assertThat(value.occurredAt()).isEqualTo(Instant.parse("2026-11-26T10:15:30Z"));
        assertThat(value.attributes()).containsEntry("orderId", "ord-9182");
    }
}
