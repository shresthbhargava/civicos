package com.civicos.platform.common.kafka;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Records searches for analytics. A search never waits for this: without a reachable broker
 * Kafka's send blocks for up to a minute, so it runs on its own thread, and events that
 * cannot be queued are dropped.
 */
@Slf4j
@Service
public class SearchEventProducer {

    private static final String TOPIC = "civicos.search.events";
    private static final int QUEUE_SIZE = 100;

    private final KafkaTemplate<String, SearchEvent> kafkaTemplate;
    private final boolean enabled;
    private final ExecutorService sender = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(QUEUE_SIZE),
            task -> {
                Thread thread = new Thread(task, "search-events");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    /** Kafka is opt-in (CIVICOS_KAFKA_ENABLED): production runs without a broker. */
    public SearchEventProducer(KafkaTemplate<String, SearchEvent> kafkaTemplate,
                               @Value("${civicos.kafka.enabled:false}") boolean enabled) {
        this.kafkaTemplate = kafkaTemplate;
        this.enabled = enabled;
    }

    public void publishSearchEvent(SearchEvent event) {
        if (enabled) {
            sender.execute(() -> send(event));
        }
    }

    private void send(SearchEvent event) {
        try {
            kafkaTemplate.send(TOPIC, event.getQuery(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.warn("Failed to publish search event: {}", ex.getMessage());
                        } else {
                            log.debug("Published search event for query: {}", event.getQuery());
                        }
                    });
        } catch (Exception e) {
            log.warn("Kafka unavailable, skipping search event: {}", e.getMessage());
        }
    }

    @PreDestroy
    void stop() {
        sender.shutdownNow();
    }
}
