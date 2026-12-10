package com.civicos.platform.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CacheSwitchTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(RedisConfig.class)
            .withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class));

    // Without a Redis server, every cached call would first wait for a connection that never comes
    @Test
    void withoutRedis_readsGoStraightToTheDatabase() {
        context.run(app -> assertThat(app.getBean(CacheManager.class)).isInstanceOf(NoOpCacheManager.class));
    }

    @Test
    void withRedisSwitchedOn_cachesInRedis() {
        context.withPropertyValues("civicos.redis.enabled=true")
                .run(app -> assertThat(app.getBean(CacheManager.class)).isInstanceOf(RedisCacheManager.class));
    }
}
