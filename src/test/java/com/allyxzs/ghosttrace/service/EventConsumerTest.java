package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EventConsumerTest {

    @Test
    void delegatesToCorrelationService() {
        CorrelationService correlation = mock(CorrelationService.class);
        EventConsumer consumer = new EventConsumer(correlation);

        EventRequest event = new EventRequest("t1", null, null, "svc", null, null,
                null, null, null, null, null, null, null, Instant.now());

        consumer.onEvent(event);

        verify(correlation).process(event);
    }

    @Test
    void processingFailureIsRethrownForRetryPolicy() {
        CorrelationService correlation = mock(CorrelationService.class);
        doThrow(new IllegalStateException("db down")).when(correlation).process(any());
        EventConsumer consumer = new EventConsumer(correlation);

        EventRequest event = new EventRequest("t1", null, null, "svc", null, null,
                null, null, null, null, null, null, null, Instant.now());

        assertThatThrownBy(() -> consumer.onEvent(event))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void nullEventDoesNotThrow() {
        CorrelationService correlation = mock(CorrelationService.class);
        EventConsumer consumer = new EventConsumer(correlation);

        org.assertj.core.api.Assertions.assertThatCode(() -> consumer.onEvent(null))
                .doesNotThrowAnyException();
    }
}
