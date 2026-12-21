package com.tomato.live.tracking;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/** One Redis subscription per app instance, feeding all of its SSE connections. */
@Configuration
public class RedisTrackingConfig {

    @Bean
    public RedisMessageListenerContainer trackingListener(RedisConnectionFactory factory, TrackingHub hub) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(hub, new ChannelTopic(TrackingPublisher.CHANNEL));
        return container;
    }
}
