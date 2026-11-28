package com.studymate.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Component
public class AuthSessionStore {
    private static final long SESSION_DAYS = 30;
    private final JdbcTemplate jdbc;

    public AuthSessionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String create(Long userId) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        jdbc.update("DELETE FROM auth_sessions WHERE expires_at <= ?", Timestamp.from(now));
        jdbc.update("INSERT INTO auth_sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                hash(token), userId, Timestamp.from(now.plus(SESSION_DAYS, ChronoUnit.DAYS)));
        return token;
    }

    public Long findUserId(String token) {
        if (token.length() != 32) return null;
        List<Long> users = jdbc.query("SELECT user_id FROM auth_sessions WHERE token_hash = ? AND expires_at > ?",
                (rs, row) -> rs.getLong(1), hash(token), Timestamp.from(Instant.now()));
        return users.isEmpty() ? null : users.getFirst();
    }

    public void remove(String token) {
        if (token.length() == 32) jdbc.update("DELETE FROM auth_sessions WHERE token_hash = ?", hash(token));
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
