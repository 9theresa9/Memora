package com.jianzhang.journal.archive.review;

import java.time.Duration;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
class ReviewCacheConfiguration {
    @Bean ReviewStatsCache reviewStatsCache(
            @Value("${journal.redis.enabled:false}") boolean enabled,
            ObjectProvider<StringRedisTemplate> templates,MeterRegistry metrics){
        if(!enabled)return ReviewStatsCache.disabled();
        var redis=templates.getObject();
        return new ReviewStatsCache(new ReviewStatsCache.Backend(){
            public String get(String key){return redis.opsForValue().get(key);}
            public void put(String key,String value,Duration ttl){redis.opsForValue().set(key,value,ttl);}
        },outcome->metrics.counter("journal.review.cache","outcome",outcome).increment());
    }
}
