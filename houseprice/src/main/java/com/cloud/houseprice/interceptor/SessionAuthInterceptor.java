package com.cloud.houseprice.interceptor;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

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
            Object handler) throws Exception {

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
            return unauthorized(response);
        }

        // 3. 检查 Redis 中对应的会话是否仍然存在
        String sessionValue = redisTemplate.opsForValue()
                .get(SESSION_KEY_PREFIX + sessionId);

        if (sessionValue == null || sessionValue.isBlank()) {
            return unauthorized(response);
        }

        // 4. 会话有效，继续执行 Controller
        return true;
    }

    private boolean unauthorized(HttpServletResponse response)
            throws IOException {

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");

        response.getWriter().write(
                "{\"error\":\"UNAUTHORIZED\",\"message\":\"请先登录\"}"
        );

        return false;
    }
}
