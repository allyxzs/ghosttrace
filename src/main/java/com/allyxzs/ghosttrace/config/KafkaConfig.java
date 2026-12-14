package com.allyxzs.ghosttrace.config;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * Contrato Kafka do GhostTrace.
 *
 * Serialização: o valor é sempre um objeto JSON plano de {@link EventRequest}
 * (nunca uma String JSON duplamente codificada), com timestamps ISO-8601 via
 * JavaTimeModule. O mapper é compartilhado entre produtor e consumidor para
 * garantir simetria. Chave da mensagem = fingerprint do evento. Produtor
 * idempotente com acks=all.
 *
 * Recuperação: o consumidor é protegido por ErrorHandlingDeserializer (payload
 * ilegível vira registro nulo em vez de travar o poll) e por um
 * DefaultErrorHandler com 2 tentativas adicionais (backoff de 1 s). Após
 * esgotadas as tentativas, o registro é descartado com log estruturado
 * (topic/partition/offset/causa) — nunca em silêncio. A cópia durável no
 * PostgreSQL, gravada pela API antes da publicação, é a fonte de verdade:
 * nenhuma perda no Kafka resulta em perda de dados de investigação.
 */
@Configuration
@EnableKafka
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Value("${ghosttrace.kafka.bootstrap-servers}")
    private String bootstrapServers;

    /**
     * Mapper compartilhado por produtor e consumidor. Fábrica estática
     * package-private para permitir testes de round-trip sem contexto Spring.
     */
    static ObjectMapper kafkaObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    @Bean
    public ProducerFactory<String, Object> producerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        // Broker fora do ar não pode segurar a thread da API: sem estes
        // limites, send() bloqueia até 60 s (max.block.ms padrão) esperando
        // metadados. A cópia durável já foi gravada; falhar rápido é melhor.
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 15_000);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        return new DefaultKafkaProducerFactory<>(props,
                new StringSerializer(),
                new JsonSerializer<>(kafkaObjectMapper()));
    }

    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String, Object> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    @Bean
    public ConsumerFactory<String, EventRequest> consumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "ghosttrace-consumer");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 100);

        JsonDeserializer<EventRequest> jsonDeserializer =
                new JsonDeserializer<>(EventRequest.class, kafkaObjectMapper());
        jsonDeserializer.ignoreTypeHeaders();

        return new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(),
                new ErrorHandlingDeserializer<>(jsonDeserializer));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, EventRequest> kafkaListenerContainerFactory(
            ConsumerFactory<String, EventRequest> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<String, EventRequest> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler());
        return factory;
    }

    private DefaultErrorHandler errorHandler() {
        return new DefaultErrorHandler((record, exception) -> log.error(
                "event=record_discarded topic={} partition={} offset={} key={} cause={}",
                record.topic(), record.partition(), record.offset(), record.key(),
                rootMessage(exception)), new FixedBackOff(1_000L, 2L));
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage();
    }
}
