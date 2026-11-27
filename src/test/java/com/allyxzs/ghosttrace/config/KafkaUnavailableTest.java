package com.allyxzs.ghosttrace.config;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Falha de conexão com o Kafka: com o broker indisponível, a publicação
 * termina com erro em tempo limitado (max.block.ms curto) — o mesmo cenário
 * tratado pelo IngestionService com log estruturado e cópia durável no
 * PostgreSQL. O erro pode surgir de forma síncrona em send() (metadados não
 * obtidos dentro de max.block.ms) ou no futuro (delivery timeout).
 */
class KafkaUnavailableTest {

    @Test
    void publishFailsFastWhenBrokerIsUnreachable() {
        Map<String, Object> props = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1",
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 500,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 500,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 2_000,
                ProducerConfig.RETRIES_CONFIG, 0);

        try (KafkaProducer<String, Object> producer = new KafkaProducer<>(
                props, new StringSerializer(), new JsonSerializer<>(KafkaConfig.kafkaObjectMapper()))) {

            EventRequest event = new EventRequest("t-down", null, null, "svc", null,
                    null, null, null, null, null, null, null, null, Instant.now());

            long start = System.nanoTime();
            try {
                producer.send(new ProducerRecord<>("ghosttrace.events", "fp", event))
                        .get(10, TimeUnit.SECONDS);
                throw new AssertionError("Publicação deveria falhar com broker indisponível");
            } catch (ExecutionException e) {
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                assertThat(e.getCause())
                        .isInstanceOf(org.apache.kafka.common.errors.TimeoutException.class);
                assertThat(elapsedMs).isLessThan(10_000);
            } catch (org.apache.kafka.common.errors.TimeoutException e) {
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                assertThat(elapsedMs).isLessThan(10_000);
            } catch (java.util.concurrent.TimeoutException e) {
                throw new AssertionError("Falha deveria ocorrer antes do timeout do teste", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Teste interrompido", e);
            }
        }
    }
}
