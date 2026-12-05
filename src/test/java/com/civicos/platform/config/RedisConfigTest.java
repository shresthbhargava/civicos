package com.civicos.platform.config;

import com.civicos.platform.domain.official.application.OfficialResponse;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class RedisConfigTest {

    // A cache that outlives a release must not turn a removed field into a server error
    @Test
    void cachedValueWithARemovedField_isStillReadable() {
        RedisSerializer<Object> serializer = RedisConfig.cacheSerializer();
        // The cache's format is a [type, value] pair
        byte[] cached = ("[\"" + OfficialResponse.class.getName() + "\",{\"fullName\":\"A\","
                + "\"contactEmail\":\"old@x.test\"}]").getBytes(StandardCharsets.UTF_8);

        Object read = serializer.deserialize(cached);

        assertThat(read).isInstanceOf(OfficialResponse.class);
        assertThat(((OfficialResponse) read).getFullName()).isEqualTo("A");
    }
}
