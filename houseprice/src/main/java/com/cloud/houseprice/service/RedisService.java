package com.cloud.houseprice.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
public class RedisService {

    private static final DefaultRedisScript<Long> INCREMENT_WITH_TTL;

    static {
        INCREMENT_WITH_TTL = new DefaultRedisScript<>();
        INCREMENT_WITH_TTL.setScriptText(
                "local count = redis.call('INCR', KEYS[1]); " +
                "if count == 1 then " +
                "redis.call('EXPIRE', KEYS[1], ARGV[1]); " +
                "end; " +
                "return count;"
        );
        INCREMENT_WITH_TTL.setResultType(Long.class);
    }

    private final StringRedisTemplate redisTemplate;

    public RedisService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void set(String key, String value, long seconds) {
        redisTemplate.opsForValue().set(
                key, value, Duration.ofSeconds(seconds));
    }

    public String get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    public void delete(String key) {
        redisTemplate.delete(key);
    }

    /**
     * Redis 原子计数。
     * 首次计数时设置过期时间，后续计数不延长窗口。
     */
    public long incrementWithExpiry(String key, long seconds) {
        Long result = redisTemplate.execute(
                INCREMENT_WITH_TTL,
                List.of(key),
                String.valueOf(seconds)
        );

        if (result == null) {
            throw new IllegalStateException(
                    "Redis rate limit counter returned null");
        }

        return result;
    }

    public long getCounter(String key) {
        String value = get(key);

        if (value == null) {
            return 0;
        }

        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "Invalid Redis counter value", e);
        }
    }

    public void setSession(String sessionId, Long userId, long seconds) {
        redisTemplate.opsForValue().set(
                "session:" + sessionId,
                String.valueOf(userId),
                Duration.ofSeconds(seconds)
        );
    }

    public String getSession(String sessionId) {
        return redisTemplate.opsForValue().get(
                "session:" + sessionId);
    }

    public void deleteSession(String sessionId) {
        redisTemplate.delete("session:" + sessionId);
    }
}