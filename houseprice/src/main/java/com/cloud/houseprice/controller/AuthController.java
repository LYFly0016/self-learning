package com.cloud.houseprice.controller;

import com.cloud.houseprice.dto.LoginRequest;
import com.cloud.houseprice.dto.RegisterRequest;
import com.cloud.houseprice.dto.UserResponse;
import com.cloud.houseprice.entity.User;
import com.cloud.houseprice.service.RedisService;
import com.cloud.houseprice.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String COOKIE_NAME = "SESSION_ID";

    private static final int SESSION_SECONDS = 1800;

    private static final int LOGIN_MAX_REQUESTS = 30;
    private static final int LOGIN_MAX_FAILURES = 10;
    private static final int REGISTER_MAX_REQUESTS = 5;

    private static final long LOGIN_WINDOW_SECONDS = 900;
    private static final long REGISTER_WINDOW_SECONDS = 3600;

    private static final SecureRandom SECURE_RANDOM =
            new SecureRandom();

    private final UserService userService;
    private final RedisService redisService;

    public AuthController(
            UserService userService,
            RedisService redisService) {

        this.userService = userService;
        this.redisService = redisService;
    }

    /**
     * 用户注册
     */
    @PostMapping("/register")
    public UserResponse register(
            @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest) {

        // IP 级别注册限流
        String ipHash = getClientIpHash(httpRequest);

        String rateKey = "rate:register:ip:" + ipHash;

        long attempts = redisService.incrementWithExpiry(
                rateKey, REGISTER_WINDOW_SECONDS);

        if (attempts > REGISTER_MAX_REQUESTS) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "too many registration attempts, try again later");
        }

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "request body is required");
        }

        // 用户名统一转小写
        String username = normalizeUsername(
                request.getUsername());

        String password = request.getPassword();

        String nickname = request.getNickname();

        if (username == null
                || !username.matches("[a-z0-9_]{3,50}")) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "username must be 3-50 letters, numbers or underscores");
        }

        validatePassword(password);

        if (nickname != null) {
            nickname = nickname.trim();

            if (nickname.length() > 50) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "nickname must be at most 50 characters");
            }

            if (nickname.isEmpty()) {
                nickname = null;
            }
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(password);
        user.setNickname(nickname);

        try {
            return UserResponse.from(
                    userService.create(user));

        } catch (IllegalArgumentException
                 | DataIntegrityViolationException e) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "username already exists");
        }
    }

    /**
     * 用户登录
     */
    @PostMapping("/login")
    public UserResponse login(
            @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse response) {

        String ipHash = getClientIpHash(httpRequest);

        // 登录请求总量限制
        String requestRateKey =
                "rate:login:request:ip:" + ipHash;

        long requestCount = redisService.incrementWithExpiry(
                requestRateKey, LOGIN_WINDOW_SECONDS);

        if (requestCount > LOGIN_MAX_REQUESTS) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "too many login requests, try again later");
        }

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "request body is required");
        }

        String username = normalizeUsername(
                request.getUsername());

        String password = request.getPassword();

        if (username == null
                || !username.matches("[a-z0-9_]{3,50}")) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "invalid username");
        }

        validateLoginPassword(password);

        // 密码错误次数限制
        String failureRateKey =
                "rate:login:failure:ip:" + ipHash;

        long failures = redisService.getCounter(
                failureRateKey);

        if (failures >= LOGIN_MAX_FAILURES) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "too many failed login attempts, try again later");
        }

        User user = userService.login(
                username, password);

        if (user == null) {

            redisService.incrementWithExpiry(
                    failureRateKey, LOGIN_WINDOW_SECONDS);

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "username or password incorrect");
        }

        // 登录成功，清除失败次数
        redisService.delete(failureRateKey);

        // 使用 256 bit 安全随机数生成 Session ID
        String sessionId = generateSessionId();

        redisService.setSession(
                sessionId,
                user.getId(),
                SESSION_SECONDS
        );

        // HTTPS 请求才设置 Secure。
        // 通过 Nginx 终止 HTTPS 时，后续还需要正确配置代理转发信息。
        String secureAttribute =
                httpRequest.isSecure() ? "; Secure" : "";

        String cookie = COOKIE_NAME + "=" + sessionId
                + "; Path=/"
                + "; HttpOnly"
                + "; SameSite=Lax"
                + "; Max-Age=" + SESSION_SECONDS
                + secureAttribute;

        response.addHeader("Set-Cookie", cookie);
        response.setHeader("Cache-Control", "no-store");

        return UserResponse.from(user);
    }

    /**
     * 获取当前登录用户
     */
    @GetMapping("/me")
    public UserResponse me(
            @CookieValue(
                    name = COOKIE_NAME,
                    required = false)
            String sessionId) {

        if (sessionId == null || sessionId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "not logged in");
        }

        String userId = redisService.getSession(sessionId);

        if (userId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "session expired or invalid");
        }

        long id;

        try {
            id = Long.parseLong(userId);
        } catch (NumberFormatException e) {
            redisService.deleteSession(sessionId);

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "invalid session");
        }

        User user = userService.findById(id);

        if (user == null) {
            redisService.deleteSession(sessionId);

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "user not found");
        }

        return UserResponse.from(user);
    }

    /**
     * 退出登录
     */
    @PostMapping("/logout")
    public String logout(
            @CookieValue(
                    name = COOKIE_NAME,
                    required = false)
            String sessionId,
            HttpServletRequest request,
            HttpServletResponse response) {

        if (sessionId != null && !sessionId.isBlank()) {
            redisService.deleteSession(sessionId);
        }

        String secureAttribute =
                request.isSecure() ? "; Secure" : "";

        response.addHeader(
                "Set-Cookie",
                COOKIE_NAME
                        + "=; Path=/"
                        + "; HttpOnly"
                        + "; SameSite=Lax"
                        + "; Max-Age=0"
                        + secureAttribute
        );

        return "logout success";
    }

    /**
     * 用户名标准化
     */
    private String normalizeUsername(String username) {

        if (username == null) {
            return null;
        }

        return username.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 注册密码校验
     * BCrypt 最多处理 72 个 UTF-8 字节。
     */
    private void validatePassword(String password) {

        if (password == null || password.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "password is required");
        }

        int bytes = password.getBytes(
                StandardCharsets.UTF_8).length;

        if (bytes < 8 || bytes > 72) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "password must be 8-72 UTF-8 bytes");
        }
    }

    /**
     * 登录密码校验。
     * 不强制最少 8 位，以兼容可能存在的旧账号。
     */
    private void validateLoginPassword(String password) {

        if (password == null || password.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "password is required");
        }

        int bytes = password.getBytes(
                StandardCharsets.UTF_8).length;

        if (bytes > 72) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "password is too long");
        }
    }

    /**
     * 生成 32 字节随机 Session ID。
     */
    private String generateSessionId() {

        byte[] token = new byte[32];

        SECURE_RANDOM.nextBytes(token);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(token);
    }

    /**
     * 对来源 IP 做 SHA-256，避免将原始 IP 写进限流 Key。
     *
     * 当前 ECS 是直接提供 HTTP 服务，因此使用 remoteAddr。
     * 后续接入 Nginx 时，需要再配置可信代理地址。
     */
    private String getClientIpHash(
            HttpServletRequest request) {

        String ip = request.getRemoteAddr();

        if (ip == null || ip.isBlank()) {
            ip = "unknown";
        }

        try {
            byte[] digest = MessageDigest
                    .getInstance("SHA-256")
                    .digest(ip.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(digest);

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(
                    "SHA-256 algorithm unavailable", e);
        }
    }
}