package com.cloud.houseprice.service;

import com.cloud.houseprice.common.BusinessException;
import com.cloud.houseprice.common.ErrorCode;
import com.cloud.houseprice.entity.User;
import com.cloud.houseprice.repository.UserRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Service
public class UserService {

    private final UserRepository userRepository;

    private final BCryptPasswordEncoder passwordEncoder =
            new BCryptPasswordEncoder();

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User login(String username, String password) {

        if (username == null || password == null) {
            return null;
        }

        String normalizedUsername =
                username.trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByUsername(normalizedUsername)
                .orElse(null);

        if (user == null) {
            return null;
        }

        if (!passwordEncoder.matches(
                password, user.getPasswordHash())) {
            return null;
        }

        return user;
    }

    public User create(User user) {

        if (user == null
                || user.getUsername() == null
                || user.getPasswordHash() == null) {
            throw new BusinessException(
                    ErrorCode.BAD_REQUEST,
                    "username and password are required");
        }

        String username = user.getUsername()
                .trim()
                .toLowerCase(Locale.ROOT);

        String password = user.getPasswordHash();

        if (!username.matches("[a-z0-9_]{3,50}")) {
            throw new BusinessException(
                    ErrorCode.BAD_REQUEST,
                    "username must be 3-50 letters, numbers or underscores");
        }

        int passwordBytes =
                password.getBytes(StandardCharsets.UTF_8).length;

        if (passwordBytes < 8 || passwordBytes > 72) {
            throw new BusinessException(
                    ErrorCode.BAD_REQUEST,
                    "password must be 8-72 UTF-8 bytes");
        }

        if (userRepository.findByUsername(username).isPresent()) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "username already exists");
        }

        user.setUsername(username);

        user.setPasswordHash(
                passwordEncoder.encode(password)
        );

        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // 并发注册时，数据库唯一索引仍然是最终防线。
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "username already exists", e);
        }
    }

    public User findById(Long id) {
        return userRepository.findById(id).orElse(null);
    }
}