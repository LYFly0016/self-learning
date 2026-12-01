package com.cloud.houseprice.interceptor;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.server.ResponseStatusException;

/**
 * 会话认证拦截器。
 * 认证失败时直接抛出 ResponseStatusException，
 * 由 GlobalExceptionHandler 统一输出错误响应。
 */
@Component
public class SessionAuthInterceptor implements HandlerInterceptor {

    private static final String COOKIE_NAME = "SESSION_ID";
    private static final String SESSION_KEY_PREFIX = "session:";

    private final StringRedisTemplate redisTemplate;

    public SessionAuthInterceptor(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler) {

        // 1. 从请求 Cookie 中获取会话 ID
        String sessionId = null;
        Cookie[] cookies = request.getCookies();

        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_NAME.equals(cookie.getName())) {
                    sessionId = cookie.getValue();
                    break;
                }
            }
        }

        // 2. 缺少会话 ID，直接拒绝
        if (sessionId == null
                || sessionId.isBlank()
                || sessionId.length() > 128) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录");
        }

        // 3. 检查 Redis 中对应的会话是否仍然存在
        String sessionValue = redisTemplate.opsForValue()
                .get(SESSION_KEY_PREFIX + sessionId);

        if (sessionValue == null || sessionValue.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "会话已失效，请重新登录");
        }

        // 4. 会话有效，继续执行 Controller
        return true;
    }
}
