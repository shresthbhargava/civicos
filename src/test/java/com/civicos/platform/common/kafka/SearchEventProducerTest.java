package com.civicos.platform.common.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchEventProducerTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, SearchEvent> kafka = mock(KafkaTemplate.class);

    // With no broker, Kafka's send blocks the calling thread for up to a minute
    @Test
    void publishing_neverMakesTheCallerWait() {
        CountDownLatch broker = new CountDownLatch(1);
        CountDownLatch attempted = new CountDownLatch(1);
        when(kafka.send(anyString(), anyString(), any())).thenAnswer(call -> {
            attempted.countDown();
            broker.await();
            return new CompletableFuture<>();
        });
        SearchEventProducer producer = new SearchEventProducer(kafka, true);
        SearchEvent event = SearchEvent.builder().query("water").build();

        try {
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                // More than can be queued: the extra events are dropped, not waited for
                for (int i = 0; i < 500; i++) {
                    producer.publishSearchEvent(event);
                }
            });
            assertThat(attempted.await(2, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } finally {
            broker.countDown();
        }
    }

    // Production has no broker: with Kafka switched off, nothing is sent or retried
    @Test
    void switchedOff_neverTouchesKafka() {
        SearchEventProducer producer = new SearchEventProducer(kafka, false);

        producer.publishSearchEvent(SearchEvent.builder().query("water").build());

        verify(kafka, after(300).never()).send(anyString(), anyString(), any());
    }
}
